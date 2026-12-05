#!/usr/bin/env python3
"""Capas provisórias (desenhadas, sem logotipos) do Nintendo 64 e do PSP.

Saída: app/src/main/res/drawable-nodpi/cover_n64.webp e cover_psp.webp (660x440).
Se houver tools/brand/console_n64.png / console_psp.png, use build_console_covers.py no lugar.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/main/res/drawable-nodpi"
S = 3  # supersampling
W, H = 660 * S, 440 * S


def bg(top, bottom, glow):
    im = Image.new("RGB", (W, H))
    d = ImageDraw.Draw(im)
    for y in range(H):
        t = y / H
        d.line([(0, y), (W, y)], fill=tuple(int(top[i] * (1 - t) + bottom[i] * t) for i in range(3)))
    g = Image.new("L", (W, H), 0)
    ImageDraw.Draw(g).ellipse((W * 0.18, H * 0.12, W * 0.82, H * 0.92), fill=150)
    g = g.filter(ImageFilter.GaussianBlur(120 * S // 3))
    im.paste(Image.new("RGB", (W, H), glow), (0, 0), g)
    return im


def shadow(im, box, r):
    s = Image.new("L", (W, H), 0)
    ImageDraw.Draw(s).ellipse(box, fill=170)
    s = s.filter(ImageFilter.GaussianBlur(r))
    im.paste(Image.new("RGB", (W, H), (5, 8, 14)), (0, 0), s)


def rr(d, box, rad, fill, outline=None, width=0):
    d.rounded_rectangle([int(v) for v in box], int(rad), fill=fill, outline=outline, width=width)


def n64():
    im = bg((18, 40, 30), (6, 14, 12), (40, 120, 80))
    shadow(im, (W * 0.12, H * 0.66, W * 0.92, H * 0.86), 40)
    d = ImageDraw.Draw(im)
    u = S
    # Console: corpo escuro, topo arredondado, cartucho no meio.
    rr(d, (110 * u, 170 * u, 470 * u, 330 * u), 46 * u, (46, 48, 56))
    rr(d, (110 * u, 170 * u, 470 * u, 300 * u), 46 * u, (62, 64, 74))
    rr(d, (150 * u, 190 * u, 430 * u, 260 * u), 30 * u, (52, 54, 63))
    rr(d, (232 * u, 130 * u, 348 * u, 220 * u), 10 * u, (90, 92, 104))   # cartucho
    rr(d, (244 * u, 142 * u, 336 * u, 190 * u), 6 * u, (120, 124, 140))
    for i, c in enumerate([(200, 60, 60), (230, 190, 50), (60, 150, 90), (50, 90, 190)]):
        d.ellipse(((150 + i * 18) * u, 282 * u, (160 + i * 18) * u, 292 * u), fill=c)
    rr(d, (360 * u, 278 * u, 420 * u, 296 * u), 8 * u, (36, 38, 44))
    # Controle de três pegadores.
    cx, cy = 470 * u, 330 * u
    d.ellipse((cx - 80 * u, cy - 48 * u, cx + 80 * u, cy + 36 * u), fill=(70, 72, 82))
    for dx in (-62, 0, 62):
        rr(d, (cx + (dx - 22) * u, cy, cx + (dx + 22) * u, cy + 78 * u), 22 * u, (62, 64, 74))
    # Direcional, analógico, botões A/B e C.
    d.rectangle((cx - 66 * u, cy - 12 * u, cx - 34 * u, cy - 2 * u), fill=(28, 28, 32))
    d.rectangle((cx - 55 * u, cy - 23 * u, cx - 45 * u, cy + 9 * u), fill=(28, 28, 32))
    d.ellipse((cx - 12 * u, cy + 8 * u, cx + 12 * u, cy + 32 * u), fill=(150, 152, 162))
    d.ellipse((cx + 30 * u, cy - 4 * u, cx + 46 * u, cy + 12 * u), fill=(47, 95, 208))
    d.ellipse((cx + 18 * u, cy - 22 * u, cx + 34 * u, cy - 6 * u), fill=(46, 158, 87))
    for px, py in ((52, -28), (64, -16), (52, -4), (40, -16)):
        d.ellipse((cx + (px - 6) * u, cy + (py - 6) * u, cx + (px + 6) * u, cy + (py + 6) * u), fill=(240, 196, 40))
    d.ellipse((cx - 7 * u, cy - 24 * u, cx + 7 * u, cy - 10 * u), fill=(200, 40, 40))
    return im


def psp():
    im = bg((24, 28, 40), (8, 10, 16), (70, 90, 130))
    shadow(im, (W * 0.1, H * 0.7, W * 0.9, H * 0.86), 40)
    d = ImageDraw.Draw(im)
    u = S
    # Corpo largo e preto brilhante, tela larga no meio.
    rr(d, (70 * u, 120 * u, 590 * u, 330 * u), 100 * u, (22, 23, 28))
    rr(d, (76 * u, 124 * u, 584 * u, 226 * u), 96 * u, (38, 40, 48))
    rr(d, (70 * u, 120 * u, 590 * u, 330 * u), 100 * u, None, outline=(80, 84, 96), width=3 * u)
    # Tela 16:9 com uma cena genérica.
    sx0, sy0, sx1, sy1 = 196 * u, 150 * u, 464 * u, 300 * u
    scr = Image.new("RGB", (sx1 - sx0, sy1 - sy0))
    sd = ImageDraw.Draw(scr)
    for y in range(scr.height):
        t = y / scr.height
        sd.line([(0, y), (scr.width, y)], fill=(int(250 - 120 * t), int(150 - 40 * t), int(90 + 80 * t)))
    sd.ellipse((scr.width * 0.6, scr.height * 0.2, scr.width * 0.78, scr.height * 0.47), fill=(255, 230, 160))
    sd.polygon([(0, scr.height), (scr.width * 0.3, scr.height * 0.45), (scr.width * 0.6, scr.height)], fill=(60, 40, 80))
    sd.polygon([(scr.width * 0.35, scr.height), (scr.width * 0.7, scr.height * 0.55), (scr.width, scr.height)], fill=(40, 28, 60))
    im.paste(scr, (sx0, sy0))
    d.rectangle((sx0, sy0, sx1, sy1), outline=(10, 10, 12), width=4 * u)
    # Direcional e analógico à esquerda.
    cx, cy = 132 * u, 200 * u
    for a in ((0, -1), (0, 1), (-1, 0), (1, 0)):
        x, y = cx + a[0] * 22 * u, cy + a[1] * 22 * u
        rr(d, (x - 10 * u, y - 10 * u, x + 10 * u, y + 10 * u), 4 * u, (64, 66, 76))
    d.ellipse((cx - 14 * u, cy + 54 * u, cx + 14 * u, cy + 82 * u), fill=(70, 72, 82))
    # Botões de ação à direita (símbolos genéricos coloridos).
    bx, by = 528 * u, 200 * u
    cols = [(60, 195, 160), (229, 72, 77), (123, 150, 242), (231, 125, 181)]
    for (ox, oy), c in zip(((0, -24), (24, 0), (0, 24), (-24, 0)), cols):
        x, y = bx + ox * u, by + oy * u
        d.ellipse((x - 12 * u, y - 12 * u, x + 12 * u, y + 12 * u), fill=(48, 50, 58))
        d.ellipse((x - 5 * u, y - 5 * u, x + 5 * u, y + 5 * u), outline=c, width=2 * u)
    for i in range(4):
        rr(d, ((250 + i * 44) * u, 308 * u, (280 + i * 44) * u, 316 * u), 4 * u, (60, 62, 72))
    return im


def save(im, name):
    dst = OUT / f"cover_{name}.webp"
    im.resize((660, 440), Image.LANCZOS).save(dst, "WEBP", quality=88, method=6)
    print(dst.relative_to(ROOT), dst.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    save(n64(), "n64")
    save(psp(), "psp")
