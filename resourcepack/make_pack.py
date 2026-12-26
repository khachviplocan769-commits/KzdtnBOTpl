#!/usr/bin/env python3
"""Sinh KzdtnUI.zip (font, nền, icon tự vẽ) và bảng bề rộng chữ cho plugin.
Chạy lại: python3 resourcepack/make_pack.py   (cần Pillow và font Inter, giấy phép OFL)."""
import io, json, zipfile, hashlib, pathlib
from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
INTER = "/usr/share/fonts/opentype/inter/"
files, widths = {}, {}

def png(img):
    b = io.BytesIO(); img.save(b, "PNG"); return b.getvalue()

def texture(name, img):
    files[f"assets/kzdtn/textures/font/{name}.png"] = png(img)

def font(name, providers, space=None):
    adv = {" ": space} if space else {}
    files[f"assets/kzdtn/font/{name}.json"] = json.dumps(
        {"providers": ([{"type": "space", "advances": adv}] if adv else []) + providers}, ensure_ascii=True).encode()

def bitmap(tex, height, ascent, rows):
    return {"type": "bitmap", "file": f"kzdtn:font/{tex}.png", "height": height, "ascent": ascent, "chars": rows}

# ---------- chữ: vẽ gấp 4 lần cho nét mịn ----------
CHARS = [chr(c) for c in range(33, 127)] + [chr(c) for c in range(0xC0, 0x100)]
CHARS += list("ĂăĐđĨĩŨũƠơƯư") + [chr(c) for c in range(0x1EA0, 0x1EFA)] + list("·…›‹–—×•°“”’")
S = 4

def face(name, ttf, px, cell_h, baseline, pad=20):
    f = ImageFont.truetype(INTER + ttf, px * S)
    cell_w, cols = 16 * S if px < 11 else 22 * S, 16
    rows = [CHARS[i:i + cols] for i in range(0, len(CHARS), cols)]
    sheet = Image.new("RGBA", (cell_w * cols, pad * S * len(rows)))
    for r, row in enumerate(rows):
        for c, ch in enumerate(row):
            cell = Image.new("L", (cell_w, pad * S))
            ImageDraw.Draw(cell).text((0, baseline * S), ch, font=f, fill=255, anchor="ls")
            cell = cell.point(lambda a: 0 if a < 24 else a)
            box = cell.getbbox()
            widths[f"{name}.{ord(ch)}"] = int(0.5 + (box[2] if box else 0) / S) + 1
            white = Image.new("RGBA", cell.size, (255, 255, 255, 0)); white.putalpha(cell)
            sheet.paste(white, (c * cell_w, r * pad * S))
    texture(name, sheet)
    return ["".join(row).ljust(cols, "\0") for row in rows]

space = {"text": 3, "bold": 3, "big": 4}
regular = face("text", "Inter-Medium.otf", 8, 11, 9)
bold = face("bold", "Inter-SemiBold.otf", 8, 11, 9)
big = face("big", "Inter-Bold.otf", 13, 17, 13)  # cell_h chỉ để tham khảo, ô thật cao pad
for name, s in space.items():
    widths[f"{name}.32"] = s
# Mỗi hình được phát ở dòng NGAY DƯỚI chỗ nó hiện ra (nếu không, nền của dòng dưới sẽ đè mất),
# nên mọi ascent bên dưới đều cộng thêm 9.
font("text", [bitmap("text", 20, 18, regular)], 3)
font("bold", [bitmap("bold", 20, 18, bold)], 3)
font("side", [bitmap("text", 20, 16, regular)], 3)
font("sub", [bitmap("text", 20, 20, regular)], 3)
font("sidebold", [bitmap("bold", 20, 16, bold)], 3)
font("big", [bitmap("big", 20, 18, big)], 4)

# ---------- nền: khối trắng rộng 1..256 px, tô màu bằng màu chữ; khoảng lùi ----------
# mặt nạ: các hàng điểm ảnh được tô trong ô cao 9 px
MASKS = {"f": (0, 9), "t": (0, 6), "b": (6, 9), "u": (0, 7), "d": (7, 9)}
providers, advances = [], {}
for m, (shape, (y0, y1)) in enumerate(MASKS.items()):
    for p in range(9):
        w = 1 << p
        img = Image.new("RGBA", (w, 9)); ImageDraw.Draw(img).rectangle([0, y0, w - 1, y1 - 1], fill="white")
        texture(f"block_{shape}{w}", img)
        providers.append(bitmap(f"block_{shape}{w}", 9, 9, [chr(0xE000 + m * 16 + p)]))
for p in range(10):
    advances[chr(0xF000 + p)] = 1 << p
    advances[chr(0xF100 + p)] = -(1 << p)
font("ui", [{"type": "space", "advances": advances}] + providers)

# ---------- icon tự vẽ 12×12 ----------
PAL = {"w": "#f4f4f8", "g": "#9a9aab", "d": "#55556a", "y": "#ffd43b", "o": "#f08c2e", "r": "#e5484d",
       "n": "#8a5a33", "b": "#4aa8ff", "e": "#4cc36b", "p": "#b48cff", "k": "#2b2b38", "s": "#e8b48c"}
ART = {
 "home": "............|.....rr.....|....rrrr....|...rrrrrr...|..rrrrrrrr..|.rrrrrrrrrr.|..wwwwwwww..|..wbbwwnnw..|..wbbwwnnw..|..wwwwwnnw..|..wwwwwnnw..|............",
 "combat": "..........ww|.........wwg|........wwg.|.......wwg..|......wwg...|.n...wwg....|.nn.wwg.....|..nnwg......|...nn.......|..nnnn......|.nn..nn.....|yy..........",
 "items": "............|......ee....|.....ee.....|...yyynyy...|..yyyyyyyy..|.ywyyyyyyyo.|.ywyyyyyyyo.|.yyyyyyyyyo.|.yyyyyyyyoo.|..yyyyyyoo..|...ooooo....|............",
 "world": "....bbbb....|..bbeebbbb..|.beeeebbbbb.|.beeebbbeeb.|bbeebbbbeeeb|bbbbbbbbeeeb|bbbbeebbbebb|bbbeeeebbbbb|.bbbeeebbbb.|.bbbbeebbbb.|..bbbbbbbb..|....bbbb....",
 "players": "....nnnn....|...nnnnnn...|...nssssn...|...sksksk...|...ssssss...|....ssss....|..bbbssbbb..|.bbbbbbbbbb.|.bbbbbbbbbb.|.sbbbbbbbbs.|.sbbbbbbbbs.|............",
 "staff": "....kkkk....|...kkkkkk...|...ssssss...|...sksksk...|...ssssss...|....ssss....|..dddwwddd..|.ddddrrdddd.|.ddddrrdddd.|.sddddrddds.|.sddddddds..|............",
 "plugins": "......g..g..|......g..g..|....oooooooo|....oooooooo|....ooooooo.|.....ooooo..|......ooo...|.....dd.....|....dd......|...dd.......|..dd........|.dd.........",
 "bots": "......r.....|......g.....|..gggggggg..|.gwwwwwwwwg.|.gwbbwwbbwg.|.gwbbwwbbwg.|.gwwwwwwwwg.|.gwkkkkkkwg.|.gwwwwwwwwg.|..gggggggg..|...d....d...|............",
 "settings": "....gg......|.g..gg..g...|..gggggg....|..gwwwwg....|gggw..wggg..|gggw..wggg..|..gwwwwg....|..gggggg.yy.|.g..gg..gyy.|....gg...yy.|.........yy.|............",
 "teams": "gggggggggggg|gbbbbbwwwwwg|gbbbbbwwwwwg|gbbbbbwwwwwg|gbbbbbwwwwwg|gwwwwwbbbbbg|gwwwwwbbbbbg|.gwwwwbbbbg.|.gwwwwbbbbg.|..gwwwbbbg..|...gwwbbg...|.....gg.....",
 "orbitals": ".......yy...|......yy....|.....yy.....|....yyyyy...|.......yy...|......yy....|.....yy.....|....y.......|..rr.rr.rr..|.rooorooor..|rooooooooor.|............",
 "horns": "...........n|..........ny|.........nyw|........nyww|.......nyww.|......nyww..|.....nyww...|....nyww....|..nnyww.....|.nyyww......|.nyww.......|..nn........",
 "structures": "............|.g.g.gg.g.g.|.gggggggggg.|.gwggggggwg.|.gggggggggg.|..gggggggg..|..ggwggwgg..|..gggkkggg..|..ggkkkkgg..|..ggkkkkgg..|..ggkkkkgg..|............",
 "row": "............|..wwwwwww...|..wwwwwwww..|..wggggggw..|..wwwwwwww..|..wggggwww..|..wwwwwwww..|..wggggggw..|..wwwwwwww..|..wggggwww..|..wwwwwwww..|............",
 "search": "...gggg.....|..g....g....|.g......g...|.g......g...|.g......g...|.g......g...|..g....g....|...gggggg...|.......ggg..|........ggg.|.........gg.|............",
 "close": "............|............|..w......w..|...w....w...|....w..w....|.....ww.....|.....ww.....|....w..w....|...w....w...|..w......w..|............|............",
}
SMALL = {
 "chevron": ["g...", ".g..", "..g.", "...g", "..g.", ".g..", "g..."],
 "left": ["...w", "..w.", ".w..", "w...", ".w..", "..w.", "...w"],
 "right": ["w...", ".w..", "..w.", "...w", "..w.", ".w..", "w..."],
 "star_on": ["....y....", "...yyy...", "yyyyyyyyy", ".yyyyyyy.", "..yyyyy..", ".yyy.yyy.", ".y.....y."],
 "star_off": ["....g....", "...g.g...", "ggg...ggg", ".g.....g.", "..g...g..", ".g..g..g.", ".gg...gg."],
 "gear": ["..g.g..", ".ggggg.", "gg...gg", ".g...g.", "gg...gg", ".ggggg.", "..g.g.."],
 "gear_off": ["..d.d..", ".ddddd.", "dd...dd", ".d...d.", "dd...dd", ".ddddd.", "..d.d.."],
 "on": ["..yyyyyyyyyyyy..", ".yyyyyyyyyyyyyy.", "yyyyyyyyywwwwyyy", "yyyyyyyywwwwwwyy", "yyyyyyyywwwwwwyy", "yyyyyyyywwwwwwyy", "yyyyyyyyywwwwyyy", ".yyyyyyyyyyyyyy.", "..yyyyyyyyyyyy.."],
 "off": ["..dddddddddddd..", ".dddddddddddddd.", "dddggggddddddddd", "ddggggggdddddddd", "ddggggggdddddddd", "ddggggggdddddddd", "dddggggddddddddd", ".dddddddddddddd.", "..dddddddddddd.."],
}
# chữ cái mã: tên -> (ký tự, [font: ascent])
def pixels(rows):
    img = Image.new("RGBA", (len(rows[0]), len(rows)))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".": img.putpixel((x, y), tuple(bytes.fromhex(PAL[ch][1:])) + (255,))
    return img

def padded(img):
    out = Image.new("RGBA", (img.width, 18)); out.paste(img, (0, 0)); return out

main, side = [], []
for i, (name, art) in enumerate(ART.items()):
    img = pixels(art.split("|")); assert img.size == (12, 12), name
    texture("icon_" + name, padded(img))
    ch = chr(0xE100 + i)
    main.append(bitmap("icon_" + name, 18, 12, [ch])); side.append(bitmap("icon_" + name, 18, 16, [ch]))
    widths[f"icon.{name}"] = f"{0xE100 + i},{img.getbbox()[2] + 1}"
for i, (name, rows) in enumerate(SMALL.items()):
    img = pixels(rows); texture(name, padded(img))
    main.append(bitmap(name, 18, 11 if img.height == 9 else 12, [chr(0xE200 + i)]))
    widths[f"icon.{name}"] = f"{0xE200 + i},{img.getbbox()[2] + 1}"
font("icon", main); font("sideicon", side)

files["pack.mcmeta"] = json.dumps({"pack": {"pack_format": 64, "supported_formats": [63, 999], "min_format": 63, "max_format": 999,
    "description": "KzdtnBOTpl: giao diện panel"}}, ensure_ascii=False).encode()
files["CREDITS.txt"] = "Chữ dựng từ font Inter (SIL Open Font License 1.1, rsms.me/inter).\nIcon và nền tự vẽ cho KzdtnBOTpl.\n".encode()

out = io.BytesIO()
with zipfile.ZipFile(out, "w") as z:
    for name in sorted(files):
        info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
        z.writestr(info, files[name])
data = out.getvalue()
(ROOT / "resourcepack/KzdtnUI.zip").write_bytes(data)
widths["sha1"] = hashlib.sha1(data).hexdigest()
(ROOT / "src/main/resources/ui/widths.properties").write_text("".join(f"{k}={v}\n" for k, v in sorted(widths.items())))
print(len(data), "bytes", widths["sha1"])
