// Prueba del generador de idioma sin abrir el juego:
//   language_pack_tool <assetsfb.wad> <tabla.tsv> <carpeta_salida> [código=spa]
// Escribe los archivos que el juego recibiría y, para revisar las fuentes, cada atlas modificado como .rgba
// (ancho x alto en el nombre, filas de arriba abajo).
#include <cstdio>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <string>

#include "font_atlas_hd.h"
#include "igb_image.h"
#include "language_pack.h"

int main(int argc, char** argv) {
  if (argc < 4) {
    std::fprintf(stderr, "uso: language_pack_tool <wad> <tabla.tsv> <salida> [código]\n");
    return 2;
  }
  const std::string code = argc > 4 ? argv[4] : "spa";
  std::vector<FILE*> files;
  std::vector<mua::zip::ReadAt> readers;
  for (int i = 0; i < 4; ++i) {
    FILE* f = std::fopen(argv[1], "rb");
    if (!f) return 1;
    files.push_back(f);
    readers.push_back([f](uint64_t offset, std::span<uint8_t> out) {
      return fseeko(f, off_t(offset), SEEK_SET) == 0 && std::fread(out.data(), 1, out.size(), f) == out.size();
    });
  }
  const uint64_t size = std::filesystem::file_size(argv[1]);
  std::ifstream t(argv[2], std::ios::binary);
  const std::string table_text((std::istreambuf_iterator<char>(t)), std::istreambuf_iterator<char>());
  const auto table = mua::language::ParseTable(table_text);
  mua::language::BuildReport report;
  const auto pack = mua::language::BuildPack(readers, size, code, table, report);
  const std::filesystem::path out = argv[3];
  for (const auto& f : pack) {
    const auto path = out / f.name;
    std::filesystem::create_directories(path.parent_path());
    std::ofstream(path, std::ios::binary).write(reinterpret_cast<const char*>(f.data.data()), f.data.size());
    if (f.name.size() > 4 && f.name.substr(f.name.size() - 4) == ".igb") {
      if (auto image = mua::igb::FindImage(f.data)) {
        auto atlas = mua::font_hd::FromBottomUp(
            image->width, image->height,
            std::span<const uint8_t>(f.data).subspan(image->pixels_offset, image->image_size));
        auto raw = path;
        raw += "." + std::to_string(atlas.width) + "x" + std::to_string(atlas.height) + ".rgba";
        std::ofstream(raw, std::ios::binary).write(reinterpret_cast<const char*>(atlas.rgba.data()), atlas.rgba.size());
      }
    }
  }
  std::printf("archivos %zu | tabla %zu | textos sueltos %zu + en paquetes %zu (%zu paquetes) | traducidos %zu de %zu | "
              "listas de fuentes %zu | tablas %zu | letras %zu | error: %s\n",
              pack.size(), table.size(), report.text_files, report.packaged_text_files, report.packages,
              report.translated, report.texts, report.font_lists, report.font_tables, report.glyphs,
              report.error.c_str());
  for (FILE* f : files) std::fclose(f);
  return pack.empty();
}
