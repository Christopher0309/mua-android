#include "language.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <memory>
#include <optional>
#include <system_error>
#include <thread>
#include <vector>

#include <rex/cvar.h>
#include <rex/filesystem.h>
#include <rex/filesystem/entry.h>
#include <rex/filesystem/file.h>
#include <rex/filesystem/vfs.h>
#include <rex/logging.h>

#include "hd_text.h"
#include "language_pack.h"
#include "zip_overlay.h"

REXCVAR_DEFINE_STRING(mua_language, "", "Marvel Ultimate Alliance",
                      "Text language code (eng, fre, ger, ita, spa); empty keeps the game's own choice");
REXCVAR_DEFINE_STRING(mua_language_dir, "", "Marvel Ultimate Alliance",
                      "Folder of prepared files for a text language the disc does not carry, added to the archive");
REXCVAR_DEFINE_STRING(mua_language_table, "", "Marvel Ultimate Alliance",
                      "Translation table the language's files are built from into mua_language_dir (once per table)");

namespace mua::language {
namespace {

using rex::X_STATUS;
using rex::filesystem::Entry;
using rex::filesystem::File;
using rex::filesystem::FileAccess;

constexpr uint32_t kWriteAccess = FileAccess::kGenericWrite | FileAccess::kFileWriteData | FileAccess::kFileAppendData;
constexpr uint32_t kReadAccess = FileAccess::kGenericRead | FileAccess::kFileReadData;

// The same in-place entry swap as the HD text overlay (see hd_text_vfs.cpp); stacking works because the swapped entry
// reads through the one it replaces.
struct ChildrenAccess : Entry {
  static std::vector<std::unique_ptr<Entry>> Entry::*Member() { return &ChildrenAccess::children_; }
};

class OverlayFile final : public File {
 public:
  OverlayFile(uint32_t file_access, Entry* entry, File* original, std::shared_ptr<const zip::Overlay> overlay)
      : File(file_access, entry), original_(original), overlay_(std::move(overlay)) {}
  ~OverlayFile() override { original_->Destroy(); }

  void Destroy() override { delete this; }

  X_STATUS ReadSync(std::span<uint8_t> buffer, size_t byte_offset, size_t* out_bytes_read) override {
    *out_bytes_read = 0;
    if (!(file_access_ & kReadAccess)) {
      return X_STATUS_ACCESS_DENIED;
    }
    const uint64_t size = overlay_->size();
    const size_t count = byte_offset >= size ? 0 : size_t(std::min<uint64_t>(buffer.size(), size - byte_offset));
    const zip::ReadAt original = [this](uint64_t offset, std::span<uint8_t> out) {
      size_t read = 0;
      return original_->ReadSync(out, size_t(offset), &read) == X_STATUS_SUCCESS && read == out.size();
    };
    if (!zip::ReadOverlay(*overlay_, original, byte_offset, buffer.first(count))) {
      return X_STATUS_END_OF_FILE;
    }
    *out_bytes_read = count;
    return X_STATUS_SUCCESS;
  }

  X_STATUS WriteSync(std::span<const uint8_t>, size_t, size_t* out_bytes_written) override {
    *out_bytes_written = 0;
    return X_STATUS_ACCESS_DENIED;
  }

 private:
  File* original_;
  std::shared_ptr<const zip::Overlay> overlay_;
};

class OverlayEntry final : public Entry {
 public:
  OverlayEntry(std::unique_ptr<Entry> original, std::shared_ptr<const zip::Overlay> overlay)
      : Entry(original->device(), original->parent(), original->path()),
        original_(std::move(original)),
        overlay_(std::move(overlay)) {
    attributes_ = original_->attributes();
    size_ = size_t(overlay_->size());
    allocation_size_ = size_;
    create_timestamp_ = original_->create_timestamp();
    access_timestamp_ = original_->access_timestamp();
    write_timestamp_ = original_->write_timestamp();
  }

  X_STATUS Open(uint32_t desired_access, File** out_file) override {
    if (desired_access & kWriteAccess) {
      return X_STATUS_ACCESS_DENIED;
    }
    File* original = nullptr;
    const X_STATUS status = original_->Open(desired_access, &original);
    if (XFAILED(status)) {
      return status;
    }
    *out_file = new OverlayFile(desired_access, this, original, overlay_);
    return X_STATUS_SUCCESS;
  }

 private:
  std::unique_ptr<Entry> original_;
  std::shared_ptr<const zip::Overlay> overlay_;
};

bool ReadWhole(Entry* entry, std::vector<uint8_t>& out) {
  File* file = nullptr;
  if (XFAILED(entry->Open(FileAccess::kGenericRead, &file)) || !file) {
    return false;
  }
  out.resize(entry->size());
  size_t got = 0;
  const bool ok = out.empty() || (file->ReadSync(out, 0, &got) == X_STATUS_SUCCESS && got == out.size());
  file->Destroy();
  return ok;
}

bool Swap(Entry* entry, std::shared_ptr<const zip::Overlay> overlay) {
  auto& siblings = entry->parent()->*ChildrenAccess::Member();
  const auto slot =
      std::find_if(siblings.begin(), siblings.end(), [&](const std::unique_ptr<Entry>& e) { return e.get() == entry; });
  if (slot == siblings.end()) {
    return false;
  }
  *slot = std::make_unique<OverlayEntry>(std::move(*slot), std::move(overlay));
  return true;
}

std::string Lower(std::string_view s) {
  std::string out(s);
  std::transform(out.begin(), out.end(), out.begin(), [](unsigned char c) { return char(std::tolower(c)); });
  return out;
}

// Every regular file under `dir`, named by its path relative to it with forward slashes.
std::vector<zip::Replacement> FilesIn(const std::filesystem::path& dir, uint64_t& bytes) {
  std::vector<zip::Replacement> files;
  std::error_code error;
  for (auto it = std::filesystem::recursive_directory_iterator(dir, error);
       !error && it != std::filesystem::recursive_directory_iterator(); it.increment(error)) {
    if (!it->is_regular_file(error)) {
      continue;
    }
    std::string name = it->path().lexically_relative(dir).generic_string();
    if (name.empty() || name.front() == '.') {
      continue;
    }
    std::ifstream in(it->path(), std::ios::binary);
    std::vector<uint8_t> data((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
    if (!in.good() && !in.eof()) {
      continue;
    }
    bytes += data.size();
    files.push_back({std::move(name), std::move(data), true});
  }
  return files;
}

// Bumped when the files built from a table change for the same table.
constexpr uint64_t kPackVersion = 1;

std::optional<std::string> ReadHostFile(const std::filesystem::path& path) {
  std::ifstream in(path, std::ios::binary);
  if (!in) {
    return std::nullopt;
  }
  return std::string((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
}

// Builds the language's files into `dir` from the archive (as the entry serves it) and the table, unless the folder
// already holds them for this table and archive.
void PreparePack(Entry* archive, const std::filesystem::path& dir, const std::filesystem::path& table_path,
                 std::string_view code) {
  const auto table_text = ReadHostFile(table_path);
  if (!table_text) {
    REXLOG_WARN("Language: translation table {} not found", rex::path_to_utf8(table_path));
    return;
  }
  const uint64_t key = TextHash(*table_text) ^ (uint64_t(archive->size()) * 0x9E3779B97F4A7C15ull) ^ kPackVersion;
  const std::string key_text = std::to_string(key);
  const std::filesystem::path key_path = dir / ".clave";
  if (ReadHostFile(key_path) == key_text) {
    return;
  }
  const auto start = std::chrono::steady_clock::now();
  const Table table = ParseTable(*table_text);
  // One open file per worker: the level packages are unpacked on several cores at once.
  const unsigned workers = std::clamp(std::thread::hardware_concurrency() / 2, 1u, 4u);
  std::vector<File*> files;
  std::vector<zip::ReadAt> readers;
  for (unsigned i = 0; i < workers; ++i) {
    File* file = nullptr;
    if (XFAILED(archive->Open(FileAccess::kGenericRead, &file)) || !file) {
      break;
    }
    files.push_back(file);
    readers.push_back([file](uint64_t offset, std::span<uint8_t> out) {
      size_t got = 0;
      return file->ReadSync(out, size_t(offset), &got) == X_STATUS_SUCCESS && got == out.size();
    });
  }
  BuildReport report;
  std::vector<PackFile> pack = BuildPack(readers, archive->size(), code, table, report);
  for (File* file : files) {
    file->Destroy();
  }
  if (pack.empty()) {
    REXLOG_WARN("Language: {} files could not be built: {}", code, report.error);
    return;
  }
  std::error_code error;
  std::filesystem::remove_all(dir, error);
  std::filesystem::create_directories(dir, error);
  size_t written = 0;
  for (const PackFile& f : pack) {
    const std::filesystem::path path = dir / std::filesystem::path(f.name);
    std::filesystem::create_directories(path.parent_path(), error);
    std::ofstream out(path, std::ios::binary | std::ios::trunc);
    out.write(reinterpret_cast<const char*>(f.data.data()), std::streamsize(f.data.size()));
    written += out.good();
  }
  if (written == pack.size()) {
    std::ofstream(key_path, std::ios::binary | std::ios::trunc) << key_text;
  }
  const auto elapsed =
      std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start).count();
  REXLOG_INFO(
      "Language: {} built in {} ms | {} table entries | {} text files + {} from {} packages | {} of {} texts "
      "translated | {} font lists, {} font tables, {} letters added",
      code, elapsed, table.size(), report.text_files, report.packaged_text_files, report.packages, report.translated,
      report.texts, report.font_lists, report.font_tables, report.glyphs);
}

}  // namespace

unsigned ConsoleLanguageFor(std::string_view code) {
  const std::string c = Lower(code);
  if (c == "eng") return 1;
  if (c == "ger") return 3;
  if (c == "fre") return 4;
  if (c == "spa") return 5;
  if (c == "ita") return 6;
  return 0;
}

std::string RewriteBuildIni(std::string_view ini, std::string_view code) {
  std::string out;
  size_t start = 0;
  bool allowed_seen = false, default_seen = false;
  while (start < ini.size()) {
    size_t end = ini.find('\n', start);
    const size_t next = end == std::string_view::npos ? ini.size() : end + 1;
    std::string_view line = ini.substr(start, next - start);
    std::string_view body = line;
    while (!body.empty() && (body.back() == '\n' || body.back() == '\r')) {
      body.remove_suffix(1);
    }
    const std::string_view newline = line.substr(body.size());  // the line's own ending, kept
    const size_t eq = body.find('=');
    const std::string key = eq == std::string_view::npos ? std::string() : Lower(body.substr(0, eq));
    auto trimmed = [](std::string s) {
      s.erase(0, s.find_first_not_of(" \t"));
      s.erase(s.find_last_not_of(" \t") + 1);
      return s;
    };
    const std::string name = trimmed(key);
    if (name == "allowedtextlanguages") {
      std::string value = trimmed(std::string(body.substr(eq + 1)));
      std::string padded = "," + Lower(value) + ",";
      if (padded.find("," + Lower(code) + ",") == std::string::npos) {
        value += value.empty() ? std::string(code) : "," + std::string(code);
      }
      out += std::string(body.substr(0, eq + 1)) + " " + value + std::string(newline);
      allowed_seen = true;
    } else if (name == "defaulttextlanguage") {
      out += std::string(body.substr(0, eq + 1)) + " " + std::string(code) + std::string(newline);
      default_seen = true;
    } else {
      out += std::string(line);
    }
    start = next;
  }
  if (!allowed_seen || !default_seen) {
    if (!out.empty() && out.back() != '\n') {
      out += "\r\n";
    }
    if (!allowed_seen) out += "AllowedTextLanguages = eng," + std::string(code) + "\r\n";
    if (!default_seen) out += "DefaultTextLanguage = " + std::string(code) + "\r\n";
  }
  return out;
}

namespace {

// build.ini with the language allowed and chosen.
void InstallBuildIni(rex::filesystem::VirtualFileSystem* vfs, std::string_view code) {
  Entry* ini = vfs->ResolvePath("game:\\build.ini");
  if (!ini || !ini->parent()) {
    REXLOG_WARN("Language: build.ini not found");
    return;
  }
  std::vector<uint8_t> original;
  if (!ReadWhole(ini, original)) {
    return;
  }
  const std::string text =
      RewriteBuildIni(std::string_view(reinterpret_cast<const char*>(original.data()), original.size()), code);
  auto overlay = std::make_shared<zip::Overlay>();
  overlay->prefix_size = 0;
  overlay->tail.assign(text.begin(), text.end());
  if (!Swap(ini, std::move(overlay))) {
    REXLOG_WARN("Language: build.ini could not be replaced");
  }
}

// The prepared files added to the archive; false leaves the archive as it was.
bool InstallPack(rex::filesystem::VirtualFileSystem* vfs, GameId game, std::string_view code) {
  const std::filesystem::path dir = REXCVAR_GET(mua_language_dir);
  const hd_text::GameAssets* assets = hd_text::AssetsFor(game);
  if (dir.empty() || !assets) {
    REXLOG_WARN("Language: {} needs prepared files (mua_language_dir)", code);
    return false;
  }
  const auto start = std::chrono::steady_clock::now();
  if (const std::string table = REXCVAR_GET(mua_language_table); !table.empty()) {
    if (Entry* archive = vfs->ResolvePath(assets->archive)) {
      PreparePack(archive, dir, table, code);
    }
  }
  std::error_code error;
  if (!std::filesystem::is_directory(dir, error)) {
    REXLOG_WARN("Language: {} | no prepared files in {}", code, rex::path_to_utf8(dir));
    return false;
  }
  uint64_t bytes = 0;
  std::vector<zip::Replacement> files = FilesIn(dir, bytes);
  Entry* entry = vfs->ResolvePath(assets->archive);
  if (files.empty() || !entry || !entry->parent()) {
    REXLOG_WARN("Language: {} | {} prepared files, archive {}", code, files.size(), entry ? "found" : "missing");
    return false;
  }
  File* file = nullptr;
  if (XFAILED(entry->Open(FileAccess::kGenericRead, &file)) || !file) {
    REXLOG_WARN("Language: {} could not be opened", assets->archive);
    return false;
  }
  const zip::ReadAt read = [file](uint64_t offset, std::span<uint8_t> out) {
    size_t got = 0;
    return file->ReadSync(out, size_t(offset), &got) == X_STATUS_SUCCESS && got == out.size();
  };
  const auto directory = zip::ReadDirectory(read, entry->size());
  file->Destroy();
  std::optional<zip::Overlay> overlay = directory ? zip::BuildOverlay(*directory, files) : std::nullopt;
  if (!overlay) {
    REXLOG_WARN("Language: {} | the archive overlay could not be built", code);
    return false;
  }
  const size_t count = overlay->replaced;
  if (!Swap(entry, std::make_shared<const zip::Overlay>(std::move(*overlay)))) {
    REXLOG_WARN("Language: {} | archive entry not replaced", code);
    return false;
  }
  const auto elapsed =
      std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start).count();
  REXLOG_INFO("Language: {} | {} files ({} KiB) from {} | {} ms", code, count, bytes / 1024, rex::path_to_utf8(dir),
              elapsed);
  return true;
}

}  // namespace

bool InstallLanguage(rex::filesystem::VirtualFileSystem* vfs, GameId game) {
  const std::string code = Lower(REXCVAR_GET(mua_language));
  if (!vfs || code.empty()) {
    return false;
  }
  const unsigned console = ConsoleLanguageFor(code);
  if (!console) {
    REXLOG_WARN("Language: unknown code {}", code);
    return false;
  }
  if (code == "eng") {
    rex::cvar::SetFlagByName("user_language", "1");
    REXLOG_INFO("Language: eng (the game's own files)");
    return true;
  }
  // The disc's own languages (Italian on the US disc) need only build.ini; the others need their files in the
  // archive first: without them (fonts above all) the title would find no font for the language and crash.
  const bool on_disc = code == "ita";
  if (!on_disc && !InstallPack(vfs, game, code)) {
    rex::cvar::SetFlagByName("user_language", "1");
    REXLOG_WARN("Language: {} unavailable, English kept", code);
    return false;
  }
  InstallBuildIni(vfs, code);
  rex::cvar::SetFlagByName("user_language", std::to_string(console));
  if (on_disc) {
    REXLOG_INFO("Language: {} (the game's own files)", code);
  }
  return true;
}

}  // namespace mua::language
