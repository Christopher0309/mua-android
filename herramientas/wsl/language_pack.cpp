#include "language_pack.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <charconv>
#include <cmath>
#include <cstring>
#include <mutex>
#include <optional>
#include <set>
#include <span>
#include <thread>
#include <unordered_map>

#include "font_atlas_hd.h"
#include "igb_image.h"

namespace mua::language {
namespace {

constexpr uint32_t kXmlbMagic = 0x11B1;
constexpr uint32_t kNone = 0xFFFFFFFF;

void Append32(std::vector<uint8_t>& out, uint32_t v) {
  out.push_back(uint8_t(v));
  out.push_back(uint8_t(v >> 8));
  out.push_back(uint8_t(v >> 16));
  out.push_back(uint8_t(v >> 24));
}

uint32_t Get32(const uint8_t* p) {
  return uint32_t(p[0]) | (uint32_t(p[1]) << 8) | (uint32_t(p[2]) << 16) | (uint32_t(p[3]) << 24);
}

bool EndsWith(std::string_view s, std::string_view suffix) {
  if (s.size() < suffix.size()) {
    return false;
  }
  for (size_t i = 0; i < suffix.size(); ++i) {
    if (std::tolower(static_cast<unsigned char>(s[s.size() - suffix.size() + i])) !=
        std::tolower(static_cast<unsigned char>(suffix[i]))) {
      return false;
    }
  }
  return true;
}

std::string Lower(std::string_view s) {
  std::string out(s);
  std::transform(out.begin(), out.end(), out.begin(), [](unsigned char c) { return char(std::tolower(c)); });
  return out;
}

// data/strings.engb -> data/strings.spab: the extension is the language code and "b".
std::string LanguageName(std::string_view english_name, std::string_view code) {
  return std::string(english_name.substr(0, english_name.size() - 4)) + std::string(code) + "b";
}

// Attribute keys whose values are text shown to the player (the ones that differ between the disc's languages).
bool IsTextKey(std::string_view key) {
  static const std::set<std::string, std::less<>> keys = {
      "text",          "description",   "displayname",      "charactername",    "name",
      "descname",      "descname1",     "descname2",        "leadername",       "descbonus",
      "title",         "arena",         "info",             "descshort",        "enttitle",
      "combotextfinisher", "combotextstarter", "savename",  "help2",            "discription",
      "desctext1",     "desctext2",     "desctext3",        "desctext4",        "desctext5",
      "skin_01_name",  "skin_02_name",  "skin_03_name",     "skin_04_name",     "skin_05_name",
      "skin_06_name"};
  return keys.count(Lower(key)) != 0;
}

// ---------------------------------------------------------------- level packages (.fb)

// Records: [path 128][name 64][u32 size][data].
constexpr size_t kRecordPath = 128;
constexpr size_t kRecordName = 64;
constexpr size_t kRecordHeader = kRecordPath + kRecordName + 4;

template <typename F>
bool ForEachRecord(const std::vector<uint8_t>& d, F&& f) {
  size_t pos = 0;
  while (pos + kRecordHeader <= d.size()) {
    const char* path = reinterpret_cast<const char*>(d.data() + pos);
    const size_t path_len = strnlen(path, kRecordPath);
    const uint32_t size = Get32(d.data() + pos + kRecordPath + kRecordName);
    const size_t data = pos + kRecordHeader;
    if (size > d.size() - data) {
      return false;
    }
    f(std::string_view(path, path_len), std::span<const uint8_t>(d.data() + data, size));
    pos = data + size;
  }
  return pos == d.size();
}

// ---------------------------------------------------------------- fonts

struct GlyphInfo {
  size_t node = 0;  // index in the table's children
  int width = 0, height = 0, baseline = 0, advance = 0, offset = 0;
  float s = 0, t = 0, s2 = 0, t2 = 0;
  bool present = false;
  bool has_node = false;
};

int IntAttr(const xmlb::Node& n, std::string_view key) {
  int v = 0;
  const std::string_view s = n.Get(key);
  std::from_chars(s.data(), s.data() + s.size(), v);
  return v;
}

float FloatAttr(const xmlb::Node& n, std::string_view key) {
  float v = 0;
  const std::string_view s = n.Get(key);
  std::from_chars(s.data(), s.data() + s.size(), v);
  return v;
}

void SetAttr(xmlb::Node& n, std::string_view key, std::string value) {
  for (auto& [k, v] : n.attributes) {
    if (k == key) {
      v = std::move(value);
      return;
    }
  }
  n.attributes.emplace_back(std::string(key), std::move(value));
}

std::string FloatText(float f) {
  char buffer[32];
  const auto r = std::to_chars(buffer, buffer + sizeof(buffer), f);
  return std::string(buffer, r.ptr);
}

// A small RGBA image, top row first.
struct Sprite {
  int w = 0, h = 0;
  std::vector<uint8_t> rgba;
  Sprite() = default;
  Sprite(int width, int height) : w(width), h(height), rgba(size_t(width) * height * 4, 0) {}
  uint8_t* At(int x, int y) { return rgba.data() + (size_t(y) * w + x) * 4; }
  const uint8_t* At(int x, int y) const { return rgba.data() + (size_t(y) * w + x) * 4; }
};

Sprite Cut(const font_hd::Atlas& atlas, const font_hd::Rect& r) {
  Sprite s(int(r.x1 - r.x0), int(r.y1 - r.y0));
  for (int y = 0; y < s.h; ++y) {
    std::memcpy(s.At(0, y), atlas.At(r.x0, r.y0 + y), size_t(s.w) * 4);
  }
  return s;
}

// Source-over of `src` onto `dst` at (x, y).
void Blend(Sprite& dst, const Sprite& src, int x, int y) {
  for (int sy = 0; sy < src.h; ++sy) {
    for (int sx = 0; sx < src.w; ++sx) {
      const int dx = x + sx, dy = y + sy;
      if (dx < 0 || dy < 0 || dx >= dst.w || dy >= dst.h) continue;
      const uint8_t* s = src.At(sx, sy);
      if (s[3] == 0) continue;
      uint8_t* d = dst.At(dx, dy);
      const float a = s[3] / 255.0f, b = d[3] / 255.0f * (1 - a), out = a + b;
      for (int c = 0; c < 3; ++c) {
        d[c] = uint8_t(std::lround((s[c] * a + d[c] * b) / std::max(out, 1e-6f)));
      }
      d[3] = uint8_t(std::lround(out * 255));
    }
  }
}

bool Differs(const uint8_t* a, const uint8_t* b) {
  if (std::abs(int(a[3]) - int(b[3])) > 40) return true;
  if (a[3] < 40 && b[3] < 40) return false;
  int diff = 0;
  for (int c = 0; c < 3; ++c) diff += std::abs(int(a[c]) - int(b[c]));
  return diff > 90;
}

// The marks drawn from the font's own letters.
struct Marks {
  bool have_acute = false;
  Sprite acute;   // the accent alone, in a box as wide as its source glyph
  int rise = 0;   // how much taller the accented letter is, in texels
  int acute_top = 0, acute_bottom = 0, acute_left = 0, acute_right = 0;  // accent bounds inside `acute`
  std::array<uint8_t, 4> fill{255, 255, 255, 255};
  std::array<uint8_t, 4> outline{0, 0, 0, 255};
};

// The accent of an accented glyph: its texels that the plain letter does not have, bottoms aligned.
std::optional<Marks> AcuteFrom(const font_hd::Atlas& atlas, const font_hd::Rect& plain, const font_hd::Rect& accented) {
  const Sprite p = Cut(atlas, plain), a = Cut(atlas, accented);
  if (a.h <= p.h || a.w == 0 || p.w == 0) return std::nullopt;
  Marks m;
  m.rise = a.h - p.h;
  m.acute = Sprite(a.w, a.h);
  const int dx = (a.w - p.w) / 2;
  int top = a.h, bottom = -1, left = a.w, right = -1;
  for (int y = 0; y < a.h; ++y) {
    for (int x = 0; x < a.w; ++x) {
      const uint8_t* src = a.At(x, y);
      if (src[3] == 0) continue;
      const int py = y - m.rise, px = x - dx;
      const bool inside_plain = py >= 0 && px >= 0 && px < p.w && py < p.h;
      if (inside_plain && !Differs(src, p.At(px, py))) continue;
      if (inside_plain && py > p.h / 2) continue;  // only the upper half can hold the mark
      std::memcpy(m.acute.At(x, y), src, 4);
      top = std::min(top, y), bottom = std::max(bottom, y), left = std::min(left, x), right = std::max(right, x);
    }
  }
  if (bottom < 0) return std::nullopt;
  m.acute_top = top, m.acute_bottom = bottom + 1, m.acute_left = left, m.acute_right = right + 1;
  // Fill and outline: the lightest and the darkest third of the accent's solid texels.
  std::vector<std::pair<int, std::array<uint8_t, 4>>> solid;
  for (int y = top; y <= bottom; ++y) {
    for (int x = left; x <= right; ++x) {
      const uint8_t* t = m.acute.At(x, y);
      if (t[3] < 160) continue;
      solid.push_back({t[0] * 3 + t[1] * 6 + t[2], {t[0], t[1], t[2], 255}});
    }
  }
  if (!solid.empty()) {
    std::sort(solid.begin(), solid.end(), [](const auto& l, const auto& r) { return l.first < r.first; });
    const size_t third = std::max<size_t>(1, solid.size() / 3);
    auto mean = [&](size_t from, size_t to) {
      std::array<uint32_t, 3> sum{};
      for (size_t i = from; i < to; ++i) for (int c = 0; c < 3; ++c) sum[c] += solid[i].second[c];
      const uint32_t n = uint32_t(to - from);
      return std::array<uint8_t, 4>{uint8_t(sum[0] / n), uint8_t(sum[1] / n), uint8_t(sum[2] / n), 255};
    };
    m.outline = mean(0, third);
    m.fill = mean(solid.size() - third, solid.size());
  }
  m.have_acute = true;
  return m;
}

// A tilde w x h texels: a sine stroke in the accent's fill colour inside a one-texel outline (`unit` texels per table
// pixel), antialiased.
Sprite DrawTilde(const Marks& m, int w, int h, float unit) {
  Sprite s(std::max(3, w), std::max(3, h));
  const float fill_r = 0.62f * unit, outer_r = fill_r + unit;
  const float x0 = outer_r, x1 = float(s.w) - outer_r;
  const float amp = std::max(0.35f * unit, (float(s.h) - 2 * outer_r) / 2);
  const float mid = float(s.h) / 2;
  constexpr int kPoints = 96;
  std::array<std::pair<float, float>, kPoints> curve;
  for (int i = 0; i < kPoints; ++i) {
    const float t = float(i) / (kPoints - 1);
    curve[i] = {x0 + (x1 - x0) * t, mid - amp * std::sin(2 * 3.14159265f * t)};
  }
  constexpr int kSub = 4;
  for (int y = 0; y < s.h; ++y) {
    for (int x = 0; x < s.w; ++x) {
      int in_fill = 0, in_any = 0;
      for (int sy = 0; sy < kSub; ++sy) {
        for (int sx = 0; sx < kSub; ++sx) {
          const float px = x + (sx + 0.5f) / kSub, py = y + (sy + 0.5f) / kSub;
          float d = 1e9f;
          for (const auto& [cx, cy] : curve) d = std::min(d, std::hypot(px - cx, py - cy));
          in_fill += d < fill_r;
          in_any += d < outer_r;
        }
      }
      if (!in_any) continue;
      uint8_t* t = s.At(x, y);
      const float f = float(in_fill) / in_any;
      for (int c = 0; c < 3; ++c) t[c] = uint8_t(std::lround(m.fill[c] * f + m.outline[c] * (1 - f)));
      t[3] = uint8_t(std::lround(255.0f * in_any / (kSub * kSub)));
    }
  }
  return s;
}

struct Recipe {
  uint32_t code;
  uint32_t base;
  enum Kind { kAcute, kTilde, kInvert } kind;
  bool always = false;  // drawn even when the font has the code (the Italian font has a trademark sign at 0xBF)
};

constexpr Recipe kRecipes[] = {
    {0xE1, 'a', Recipe::kAcute}, {0xE9, 'e', Recipe::kAcute}, {0xED, 'i', Recipe::kAcute},
    {0xF3, 'o', Recipe::kAcute}, {0xFA, 'u', Recipe::kAcute}, {0xC1, 'A', Recipe::kAcute},
    {0xC9, 'E', Recipe::kAcute}, {0xCD, 'I', Recipe::kAcute}, {0xD3, 'O', Recipe::kAcute},
    {0xDA, 'U', Recipe::kAcute}, {0xF1, 'n', Recipe::kTilde}, {0xD1, 'N', Recipe::kTilde},
    {0xA1, '!', Recipe::kInvert}, {0xBF, '?', Recipe::kInvert, true},
};

// Pairs a font may already have to take the accent from: lower case first for lower case letters.
constexpr std::pair<uint32_t, uint32_t> kAcuteLower[] = {{'o', 0xF3}, {'e', 0xE9}, {'u', 0xFA}, {'a', 0xE1}};
constexpr std::pair<uint32_t, uint32_t> kAcuteUpper[] = {{'O', 0xD3}, {'E', 0xC9}, {'U', 0xDA}, {'A', 0xC1}};

struct NewGlyph {
  Recipe recipe;
  int w = 0, h = 0;    // texels at the table's own size
  int x = 0, y = 0;    // place in the enlarged atlas, at the table's own size
  int rise = 0;
};

struct FontPlan {
  std::vector<GlyphInfo> glyphs;  // by code, 256
  std::vector<NewGlyph> added;
  uint32_t width = 0, height = 0;  // atlas size the table's coordinates were made for (texels per unit 1)
  uint32_t new_height = 0;
};

// One table and the atlases drawn for it. Returns the number of glyphs added (0: nothing to do).
size_t AddGlyphs(xmlb::Node& table, std::vector<font_hd::Atlas*> atlases) {
  if (atlases.empty()) return 0;
  std::vector<GlyphInfo> g(256);
  for (size_t i = 0; i < table.children.size(); ++i) {
    const xmlb::Node& n = table.children[i];
    if (n.name != "glyph") continue;
    const int code = IntAttr(n, "num");
    if (code < 0 || code > 255) continue;
    GlyphInfo& info = g[size_t(code)];
    info.node = i;
    info.has_node = true;
    info.width = IntAttr(n, "width"), info.height = IntAttr(n, "height");
    info.baseline = IntAttr(n, "baseline"), info.advance = IntAttr(n, "horizadvance");
    info.offset = IntAttr(n, "horizoffset");
    info.s = FloatAttr(n, "s"), info.t = FloatAttr(n, "t"), info.s2 = FloatAttr(n, "s2"), info.t2 = FloatAttr(n, "t2");
    info.present = info.width > 0 && info.height > 0 && info.s2 > info.s && info.t2 > info.t;
  }
  const font_hd::Atlas& first = *atlases.front();
  auto rect = [&](const font_hd::Atlas& atlas, uint32_t code) {
    xmlb::Glyph glyph;
    glyph.s = g[code].s, glyph.t = g[code].t, glyph.s2 = g[code].s2, glyph.t2 = g[code].t2;
    return font_hd::GlyphRect(glyph, atlas.width, atlas.height);
  };
  auto find_pair = [&](std::span<const std::pair<uint32_t, uint32_t>> pairs) -> std::optional<std::pair<uint32_t, uint32_t>> {
    for (const auto& p : pairs) {
      if (g[p.first].present && g[p.second].present && g[p.second].height > g[p.first].height) return p;
    }
    return std::nullopt;
  };
  const auto lower_pair = find_pair(kAcuteLower);
  const auto upper_pair = find_pair(kAcuteUpper);
  if (!lower_pair && !upper_pair) return 0;

  // Texels per table pixel (HD atlases are drawn at a multiple of the table's size).
  float scale = 1;
  {
    const auto& p = lower_pair ? *lower_pair : *upper_pair;
    const font_hd::Rect r = rect(first, p.first);
    scale = std::max(1.0f, std::round(float(r.x1 - r.x0) / float(std::max(1, g[p.first].width))));
  }

  std::vector<NewGlyph> added;
  for (const Recipe& recipe : kRecipes) {
    if ((g[recipe.code].present && !recipe.always) || !g[recipe.base].present) continue;
    const bool upper = recipe.base >= 'A' && recipe.base <= 'Z';
    const auto& pair = upper ? (upper_pair ? upper_pair : lower_pair) : (lower_pair ? lower_pair : upper_pair);
    NewGlyph n{recipe};
    const GlyphInfo& b = g[recipe.base];
    if (recipe.kind == Recipe::kInvert) {
      n.w = b.width, n.h = b.height, n.rise = 0;
    } else if (recipe.kind == Recipe::kTilde) {
      const int rise = std::max(4, g[pair->second].height - g[pair->first].height + 1);
      n.w = b.width, n.h = b.height + rise, n.rise = rise;
    } else {
      const int rise = g[pair->second].height - g[pair->first].height;
      n.w = std::max(b.width, g[pair->second].width), n.h = b.height + rise, n.rise = rise;
    }
    added.push_back(n);
  }
  if (added.empty()) return 0;

  // Room for the new glyphs: the atlas doubled in height, new cells packed in the added half.
  const uint32_t unit_w = uint32_t(std::lround(first.width / scale)), unit_h = uint32_t(std::lround(first.height / scale));
  int x = 1, y = int(unit_h) + 1, row = 0;
  for (NewGlyph& n : added) {
    if (x + n.w + 1 > int(unit_w)) x = 1, y += row + 2, row = 0;
    n.x = x, n.y = y;
    x += n.w + 2;
    row = std::max(row, n.h);
  }
  uint32_t new_unit_h = unit_h * 2;
  while (uint32_t(y + row + 1) > new_unit_h) new_unit_h += unit_h;

  for (font_hd::Atlas* atlas : atlases) {
    const font_hd::Atlas old = *atlas;
    const float sc = float(old.width) / float(unit_w);
    font_hd::Atlas grown;
    grown.width = old.width;
    grown.height = uint32_t(std::lround(new_unit_h * sc));
    grown.rgba.assign(size_t(grown.width) * grown.height * 4, 0);
    std::memcpy(grown.rgba.data(), old.rgba.data(), old.rgba.size());
    std::optional<Marks> lower_marks, upper_marks;
    if (lower_pair) lower_marks = AcuteFrom(old, rect(old, lower_pair->first), rect(old, lower_pair->second));
    if (upper_pair) upper_marks = AcuteFrom(old, rect(old, upper_pair->first), rect(old, upper_pair->second));
    for (const NewGlyph& n : added) {
      const bool upper = n.recipe.base >= 'A' && n.recipe.base <= 'Z';
      const std::optional<Marks>& marks = upper ? (upper_marks ? upper_marks : lower_marks)
                                                : (lower_marks ? lower_marks : upper_marks);
      const Sprite base = Cut(old, rect(old, n.recipe.base));
      const int cw = int(std::lround(n.w * sc)), ch = int(std::lround(n.h * sc));
      Sprite cell(cw, ch);
      if (n.recipe.kind == Recipe::kInvert) {
        for (int yy = 0; yy < base.h && yy < ch; ++yy)
          for (int xx = 0; xx < base.w && xx < cw; ++xx)
            std::memcpy(cell.At(xx, yy), base.At(base.w - 1 - xx, base.h - 1 - yy), 4);
      } else if (marks) {
        const int rise = ch - base.h;
        const int bx = (cw - base.w) / 2;
        Blend(cell, base, bx, rise);
        if (n.recipe.kind == Recipe::kAcute) {
          // The accent keeps its place over the letter's centre; its box is as tall as the accented letter.
          const int ax = (cw - marks->acute.w) / 2;
          const int ay = ch - marks->acute.h;
          Blend(cell, marks->acute, ax, ay);
        } else {
          // Over the letter's own top, centred on its ink.
          int top = base.h, left = base.w, right = -1;
          for (int yy = 0; yy < base.h; ++yy)
            for (int xx = 0; xx < base.w; ++xx)
              if (base.At(xx, yy)[3] >= 128) top = std::min(top, yy), left = std::min(left, xx), right = std::max(right, xx);
          if (right < 0) left = 0, right = base.w - 1, top = 0;
          const int ink = right - left + 1;
          const int tw = std::max(int(std::lround(4 * sc)), int(std::lround(ink * 0.78f)));
          const int th = std::max(int(std::lround(3 * sc)), rise + top - int(std::lround(0.2f * sc)));
          const Sprite tilde = DrawTilde(*marks, tw, std::min(th, rise + top), sc);
          const int tx = bx + left + (ink - tilde.w) / 2;
          Blend(cell, tilde, tx, std::max(0, rise + top - tilde.h));
        }
      }
      const int px = int(std::lround(n.x * sc)), py = int(std::lround(n.y * sc));
      for (int yy = 0; yy < cell.h; ++yy) {
        if (py + yy >= int(grown.height)) break;
        std::memcpy(grown.At(uint32_t(px), uint32_t(py + yy)), cell.At(0, yy),
                    size_t(std::min(cell.w, int(grown.width) - px)) * 4);
      }
    }
    *atlas = std::move(grown);
  }

  // Table: the old coordinates over the taller atlas, then the new glyphs.
  const float ratio = float(unit_h) / float(new_unit_h);
  for (xmlb::Node& n : table.children) {
    if (n.name != "glyph") continue;
    const float t = FloatAttr(n, "t"), t2 = FloatAttr(n, "t2");
    if (t != 0 || t2 != 0) {
      SetAttr(n, "t", FloatText(t * ratio));
      SetAttr(n, "t2", FloatText(t2 * ratio));
    }
  }
  for (const NewGlyph& n : added) {
    const GlyphInfo& b = g[n.recipe.base];
    xmlb::Node* node = g[n.recipe.code].has_node ? &table.children[g[n.recipe.code].node] : nullptr;
    if (!node) {
      table.children.push_back(xmlb::Node{"glyph", {}, {}});
      node = &table.children.back();
    }
    const int extra_w = n.w - b.width;
    SetAttr(*node, "baseline", std::to_string(b.baseline + n.rise));
    SetAttr(*node, "height", std::to_string(n.h));
    SetAttr(*node, "horizadvance", std::to_string(b.advance));
    SetAttr(*node, "horizoffset", std::to_string(b.offset - extra_w / 2));
    SetAttr(*node, "num", std::to_string(n.recipe.code));
    SetAttr(*node, "s", FloatText(float(n.x) / float(unit_w)));
    SetAttr(*node, "s2", FloatText(float(n.x + n.w) / float(unit_w)));
    SetAttr(*node, "t", FloatText(float(n.y) / float(new_unit_h)));
    SetAttr(*node, "t2", FloatText(float(n.y + n.h) / float(new_unit_h)));
    SetAttr(*node, "width", std::to_string(n.w));
  }
  return added.size();
}

}  // namespace

uint64_t TextHash(std::string_view text) {
  uint64_t h = 0xcbf29ce484222325ull;
  for (unsigned char c : text) {
    h ^= c;
    h *= 0x100000001b3ull;
  }
  return h;
}

Table ParseTable(std::string_view utf8) {
  Table table;
  size_t start = 0;
  while (start < utf8.size()) {
    size_t end = utf8.find('\n', start);
    if (end == std::string_view::npos) end = utf8.size();
    std::string_view line = utf8.substr(start, end - start);
    start = end + 1;
    if (!line.empty() && line.back() == '\r') line.remove_suffix(1);
    if (line.size() < 18 || line[0] == '#' || line[16] != '\t') continue;
    uint64_t hash = 0;
    if (std::from_chars(line.data(), line.data() + 16, hash, 16).ptr != line.data() + 16) continue;
    // UTF-8 to the files' 8-bit encoding (Latin-1); escapes \n \t \\.
    std::string text;
    for (size_t i = 17; i < line.size(); ++i) {
      unsigned char c = static_cast<unsigned char>(line[i]);
      if (c == '\\' && i + 1 < line.size()) {
        const char e = line[++i];
        text += e == 'n' ? '\n' : e == 't' ? '\t' : e == 'r' ? '\r' : e;
        continue;
      }
      if (c < 0x80) {
        text += char(c);
      } else if ((c & 0xE0) == 0xC0 && i + 1 < line.size()) {
        const uint32_t cp = ((c & 0x1F) << 6) | (static_cast<unsigned char>(line[++i]) & 0x3F);
        text += cp < 256 ? char(cp) : '?';
      } else {
        // Three- and four-byte sequences are outside Latin-1.
        const size_t extra = (c & 0xF0) == 0xE0 ? 2 : 3;
        i += extra;
        text += '?';
      }
    }
    table[hash] = std::move(text);
  }
  return table;
}

std::vector<uint8_t> Serialize(const xmlb::Node& root) {
  std::vector<const xmlb::Node*> order;
  std::vector<const xmlb::Node*> stack{&root};
  while (!stack.empty()) {
    const xmlb::Node* n = stack.back();
    stack.pop_back();
    order.push_back(n);
    for (auto it = n->children.rbegin(); it != n->children.rend(); ++it) stack.push_back(&*it);
  }
  std::unordered_map<const xmlb::Node*, uint32_t> position;
  uint32_t offset = 8;
  for (const xmlb::Node* n : order) {
    position[n] = offset;
    offset += 16 + 8 * uint32_t(n->attributes.size());
  }
  const uint32_t base = offset;
  std::unordered_map<std::string, uint32_t> strings;
  std::vector<uint8_t> table;
  auto string_at = [&](const std::string& s) {
    auto [it, inserted] = strings.emplace(s, base + uint32_t(table.size()));
    if (inserted) {
      table.insert(table.end(), s.begin(), s.end());
      table.push_back(0);
    }
    return it->second;
  };
  for (const xmlb::Node* n : order) {
    string_at(n->name);
    for (const auto& [k, v] : n->attributes) string_at(k), string_at(v);
  }
  std::vector<uint8_t> out;
  out.reserve(base + table.size());
  Append32(out, kXmlbMagic);
  Append32(out, 1);
  // Sibling links: the next child of the same parent.
  std::unordered_map<const xmlb::Node*, uint32_t> next;
  for (const xmlb::Node* n : order) {
    for (size_t i = 0; i + 1 < n->children.size(); ++i) next[&n->children[i]] = position[&n->children[i + 1]];
  }
  for (const xmlb::Node* n : order) {
    const auto it = next.find(n);
    Append32(out, strings[n->name]);
    Append32(out, it == next.end() ? kNone : it->second);
    Append32(out, n->children.empty() ? kNone : position[&n->children.front()]);
    Append32(out, uint32_t(n->attributes.size()));
    for (const auto& [k, v] : n->attributes) {
      Append32(out, strings[k]);
      Append32(out, strings[v]);
    }
  }
  out.insert(out.end(), table.begin(), table.end());
  return out;
}

size_t Translate(xmlb::Node& node, const Table& table) {
  size_t changed = 0;
  for (auto& [k, v] : node.attributes) {
    if (v.empty() || !IsTextKey(k)) continue;
    const auto it = table.find(TextHash(v));
    if (it != table.end() && it->second != v) {
      v = it->second;
      ++changed;
    }
  }
  for (xmlb::Node& child : node.children) changed += Translate(child, table);
  return changed;
}

std::vector<PackFile> BuildPack(const std::vector<zip::ReadAt>& readers, uint64_t archive_size, std::string_view code,
                                const Table& table, BuildReport& report) {
  std::vector<PackFile> out;
  if (readers.empty()) {
    report.error = "no archive reader";
    return out;
  }
  const auto directory = zip::ReadDirectory(readers.front(), archive_size);
  if (!directory) {
    report.error = "the archive's central directory could not be read";
    return out;
  }
  std::mutex lock;
  std::set<std::string> written;
  auto add_text = [&](std::string_view english_name, std::span<const uint8_t> data, bool packaged) {
    const std::string name = LanguageName(english_name, code);
    {
      std::lock_guard<std::mutex> guard(lock);
      if (!written.insert(Lower(name)).second) return;
    }
    auto root = xmlb::Parse(data);
    if (!root) return;
    size_t texts = 0;
    std::vector<xmlb::Node*> stack{&*root};
    while (!stack.empty()) {
      xmlb::Node* n = stack.back();
      stack.pop_back();
      for (const auto& [k, v] : n->attributes) texts += IsTextKey(k) && !v.empty();
      for (xmlb::Node& c : n->children) stack.push_back(&c);
    }
    const size_t changed = Translate(*root, table);
    std::vector<uint8_t> bytes = Serialize(*root);
    std::lock_guard<std::mutex> guard(lock);
    out.push_back({name, std::move(bytes)});
    (packaged ? report.packaged_text_files : report.text_files)++;
    report.texts += texts;
    report.translated += changed;
  };

  // Loose text files and the level packages.
  std::vector<const zip::CentralEntry*> packages;
  for (const zip::CentralEntry& entry : directory->entries) {
    if (EndsWith(entry.name, ".engb")) {
      if (auto data = zip::ReadEntry(readers.front(), entry)) add_text(entry.name, *data, false);
    } else if (EndsWith(entry.name, ".fb")) {
      packages.push_back(&entry);
    }
  }
  std::atomic<size_t> next{0};
  auto worker = [&](const zip::ReadAt& read) {
    for (size_t i = next++; i < packages.size(); i = next++) {
      auto data = zip::ReadEntry(read, *packages[i]);
      if (!data) continue;
      ForEachRecord(*data, [&](std::string_view path, std::span<const uint8_t> record) {
        if (EndsWith(path, ".engb")) add_text(path, record, true);
      });
      std::lock_guard<std::mutex> guard(lock);
      ++report.packages;
    }
  };
  std::vector<std::thread> threads;
  for (size_t i = 1; i < readers.size(); ++i) threads.emplace_back(worker, std::cref(readers[i]));
  worker(readers.front());
  for (std::thread& t : threads) t.join();

  // Fonts: the 360 font lists get the language (as the Italian or English entry), their tables and atlases the
  // letters they lack.
  auto read_entry = [&](std::string_view name) -> std::optional<std::vector<uint8_t>> {
    const zip::CentralEntry* entry = zip::Find(*directory, name);
    return entry ? zip::ReadEntry(readers.front(), *entry) : std::nullopt;
  };
  std::map<std::string, std::set<std::string>> tables;  // table path -> texture paths drawn for it
  for (const zip::CentralEntry& entry : directory->entries) {
    const std::string lower = Lower(entry.name);
    if (lower.rfind("ui/fonts/fonts_360", 0) != 0 || !EndsWith(lower, ".xmlb")) continue;
    auto data = zip::ReadEntry(readers.front(), entry);
    auto root = data ? xmlb::Parse(*data) : std::nullopt;
    if (!root || root->name != "FONTFILES") continue;
    std::vector<xmlb::Node> extra;
    bool has_code = false;
    for (const xmlb::Node& font : root->children) {
      if (Lower(font.Get("language")) == Lower(code)) has_code = true;
    }
    for (const char* from : {"ita", "eng"}) {
      if (has_code || !extra.empty()) break;
      for (const xmlb::Node& font : root->children) {
        if (Lower(font.Get("language")) != from) continue;
        xmlb::Node copy = font;
        SetAttr(copy, "language", std::string(code));
        extra.push_back(std::move(copy));
      }
    }
    for (const xmlb::Node& font : root->children) {
      const std::string data_name = "ui/fonts/" + std::string(font.Get("data")) + ".xmlb";
      const std::string texture = "textures/fonts/" + std::string(font.Get("texture")) + ".igb";
      tables[Lower(data_name)].insert(Lower(texture));
    }
    if (!extra.empty()) {
      for (xmlb::Node& e : extra) root->children.push_back(std::move(e));
      out.push_back({entry.name, Serialize(*root)});
      ++report.font_lists;
    }
  }
  for (const auto& [table_name, textures] : tables) {
    const zip::CentralEntry* table_entry = zip::Find(*directory, table_name);
    auto table_data = table_entry ? zip::ReadEntry(readers.front(), *table_entry) : std::nullopt;
    auto root = table_data ? xmlb::Parse(*table_data) : std::nullopt;
    if (!root || root->name != "FONT_TABLE") continue;
    struct Loaded {
      const zip::CentralEntry* entry;
      std::vector<uint8_t> igb;
      font_hd::Atlas atlas;
    };
    std::vector<Loaded> loaded;
    bool ok = true;
    for (const std::string& texture : textures) {
      const zip::CentralEntry* e = zip::Find(*directory, texture);
      auto igb = e ? zip::ReadEntry(readers.front(), *e) : std::nullopt;
      auto image = igb ? igb::FindImage(*igb) : std::nullopt;
      if (!image || image->components != 4) {
        ok = false;
        break;
      }
      font_hd::Atlas atlas = font_hd::FromBottomUp(
          image->width, image->height, std::span<const uint8_t>(*igb).subspan(image->pixels_offset, image->image_size));
      loaded.push_back({e, std::move(*igb), std::move(atlas)});
    }
    if (!ok || loaded.empty()) continue;
    // All atlases of one table must have the same size for one layout.
    if (std::any_of(loaded.begin(), loaded.end(), [&](const Loaded& l) {
          return l.atlas.width != loaded.front().atlas.width || l.atlas.height != loaded.front().atlas.height;
        })) {
      continue;
    }
    std::vector<font_hd::Atlas*> atlases;
    for (Loaded& l : loaded) atlases.push_back(&l.atlas);
    const size_t added = AddGlyphs(*root, atlases);
    if (!added) continue;
    out.push_back({table_entry->name, Serialize(*root)});
    for (Loaded& l : loaded) {
      auto rebuilt = igb::ReplaceImage(l.igb, l.atlas.width, l.atlas.height, font_hd::ToBottomUp(l.atlas));
      if (rebuilt) out.push_back({l.entry->name, std::move(*rebuilt)});
    }
    ++report.font_tables;
    report.glyphs += added;
  }
  return out;
}

}  // namespace mua::language
