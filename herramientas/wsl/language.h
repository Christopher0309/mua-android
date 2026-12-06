#pragma once

#include <string>
#include <string_view>

#include "game_definition.h"

namespace rex::filesystem {
class VirtualFileSystem;
}

// Text language: the title chooses its text files (.engb, .itab, .spab...) by the console language among the ones its
// build.ini allows. A language the disc does not carry is added from a folder of prepared files (mua_language_dir),
// served through an in-memory overlay of the archive; the game files are not changed.
namespace mua::language {

inline constexpr char kSettingKey[] = "mua_language";

// Xbox console language for a three-letter text language code (eng, fre, ger, ita, spa); 0 when unknown.
unsigned ConsoleLanguageFor(std::string_view code);

// build.ini with `code` allowed and chosen for text; the rest of the file is kept as it is.
std::string RewriteBuildIni(std::string_view ini, std::string_view code);

// Must run before the title opens its archive and reads build.ini.
bool InstallLanguage(rex::filesystem::VirtualFileSystem* vfs, GameId game);

}  // namespace mua::language
