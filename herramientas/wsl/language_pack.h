#pragma once

#include <cstdint>
#include <functional>
#include <map>
#include <string>
#include <string_view>
#include <vector>

#include "xmlb.h"
#include "zip_overlay.h"

// Builds the files a text language the disc does not carry needs, from the game's own archive and a translation
// table: every English text file (.engb, loose or inside the level packages) as the language's file (.spab for
// Spanish) with its texts translated, the font lists with the language added, and the fonts with the letters the
// language needs and the disc lacks drawn from the ones it has (á from a and the accent of ó, ñ from n, ¡ from !).
namespace mua::language {

// Translation table: FNV-1a 64 of the English text (the file's own bytes) -> translated text in the files' encoding.
using Table = std::map<uint64_t, std::string>;

uint64_t TextHash(std::string_view text);

// Lines "<16 hex digits>\t<text>"; the text is UTF-8 with \n, \t and \\ escapes. Lines starting with # are notes.
Table ParseTable(std::string_view utf8);

// Raven binary XML back to bytes, strings in order of first use.
std::vector<uint8_t> Serialize(const xmlb::Node& root);

// Translates the attribute values found in the table; returns how many changed.
size_t Translate(xmlb::Node& node, const Table& table);

struct PackFile {
  std::string name;  // archive path
  std::vector<uint8_t> data;
};

struct BuildReport {
  size_t text_files = 0;
  size_t packaged_text_files = 0;
  size_t texts = 0;
  size_t translated = 0;
  size_t packages = 0;
  size_t font_lists = 0;
  size_t font_tables = 0;
  size_t glyphs = 0;
  std::string error;
};

// `code` is the three-letter language code (spa); the texts are translated from English. `readers` read the archive,
// one per worker thread (at least one); the level packages are unpacked on all of them at once.
std::vector<PackFile> BuildPack(const std::vector<zip::ReadAt>& readers, uint64_t archive_size, std::string_view code,
                                const Table& table, BuildReport& report);

}  // namespace mua::language
