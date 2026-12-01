#!/usr/bin/env python3
"""Gera ícone, ícone monocromático, splash, banner de TV, símbolo do menu e ícones do site.

Fontes:
  tools/brand/icone.png  arte do ícone (quadrada, fundo azul-marinho, direcional creme e dois
                         botões laranja). É a fonte de tudo que mostra só o símbolo.
  tools/brand/logo.png   logo com o nome ONZETEC GAMES (fundo transparente): banner da TV e
                         telas com o nome escrito.
Uso: python3 tools/brand/build_brand.py  (requer Pillow)
"""
import os

from PIL import Image, ImageChops, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..", "..")
RES = os.path.join(ROOT, "app", "src", "main", "res")
SITE = os.path.join(ROOT, "site")
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
# Fundo do ícone adaptativo: a cor da borda escura da arte (a arte se funde nele).
EDGE = (1, 2, 14)


def out(folder, name, img):
    d = os.path.join(RES, folder)
    os.makedirs(d, exist_ok=True)
    img.save(os.path.join(d, name), optimize=True)


def symbols(art):
    """Só o direcional e os botões (com o brilho), em fundo transparente, recortado justo.

    Creme e laranja têm muito mais vermelho que azul; o fundo azul-marinho tem o contrário.
    """
    rgb = art.convert("RGB")
    r, _, b = rgb.split()
    diff = ImageChops.subtract(r, b)  # vermelho - azul (0 no fundo)
    alpha = diff.point(lambda v: max(0, min(255, (v - 12) * 7)))
    sym = rgb.convert("RGBA")
    sym.putalpha(alpha)
    return sym.crop(alpha.point(lambda v: 255 if v > 24 else 0).getbbox())


def feathered(art, size, edge_frac=0.06):
    """A arte inteira, com as bordas se dissolvendo (sem emenda com o fundo do ícone)."""
    img = art.convert("RGBA").resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size, size), 0)
    e = max(1, int(size * edge_frac))
    ImageDraw.Draw(mask).rectangle((e, e, size - 1 - e, size - 1 - e), fill=255)
    img.putalpha(mask.filter(ImageFilter.GaussianBlur(e / 2)))
    return img


def fit(img, max_w, max_h):
    k = min(max_w / img.width, max_h / img.height)
    return img.resize((max(1, int(img.width * k)), max(1, int(img.height * k))), Image.LANCZOS)


def paste_center(canvas, img, cx=None, cy=None):
    cx = canvas.width // 2 if cx is None else cx
    cy = canvas.height // 2 if cy is None else cy
    canvas.paste(img, (cx - img.width // 2, cy - img.height // 2), img)


def radial(w, h, center=(0, 22, 72), edge=EDGE):
    """Fundo azul com luz no centro, como a arte do ícone."""
    small = Image.new("RGB", (64, 36 if h < w else 64))
    px = small.load()
    for y in range(small.height):
        for x in range(small.width):
            dx = (x + 0.5) / small.width - 0.5
            dy = ((y + 0.5) / small.height - 0.5) * (small.height / small.width)
            t = min(1.0, (dx * dx + dy * dy) ** 0.5 / 0.62)
            px[x, y] = tuple(int(center[i] * (1 - t) + edge[i] * t) for i in range(3))
    return small.resize((w, h), Image.BICUBIC)


def main():
    art = Image.open(os.path.join(HERE, "icone.png")).convert("RGB")
    sym = symbols(art)
    logo = Image.open(os.path.join(HERE, "logo.png")).convert("RGBA")
    logo = logo.crop(logo.getchannel("A").point(lambda v: 255 if v > 20 else 0).getbbox())

    # Ícone adaptativo (108 dp): a arte inteira em ~84 dp sobre o fundo escuro da borda. Os
    # símbolos ficam dentro da zona segura de 66 dp, então nenhuma máscara (círculo, gota,
    # quadrado) corta o direcional ou os botões.
    mono_mask = sym.getchannel("A").point(lambda v: 255 if v > 90 else 0)
    mono = Image.new("RGBA", sym.size, (255, 255, 255, 0))
    mono.putalpha(mono_mask)
    for folder, k in DENSITIES.items():
        size = int(108 * k)
        fg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        paste_center(fg, feathered(art, int(84 * k)))
        out(f"drawable-{folder}", "ic_launcher_foreground.png", fg)
        # Monocromático (ícones temáticos do Android 13+): só os símbolos, em ~56 dp.
        m = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        paste_center(m, fit(mono, int(56 * k), int(56 * k)))
        out(f"drawable-{folder}", "ic_launcher_monochrome.png", m)

    # Splash (Android 12+): área de 288 dp; o símbolo cabe no círculo central de 192 dp.
    splash = Image.new("RGBA", (288 * 4, 288 * 4), (0, 0, 0, 0))
    paste_center(splash, fit(sym, 150 * 4, 150 * 4))
    out("drawable-xxxhdpi", "splash_icon.png", splash)

    # Banner da TV (320×180 dp = 640×360 px em xhdpi): símbolo novo + o nome do logo.
    w, h = 640, 360
    banner = radial(w, h)
    alpha = logo.getchannel("A")
    rows = [alpha.crop((0, y, logo.width, y + 1)).getextrema()[1] > 20 for y in range(logo.height)]
    gap = max((y for y in range(1, logo.height) if rows[y - 1] and not rows[y]), default=0)
    name = logo.crop((0, gap, logo.width, logo.height))
    name = name.crop(name.getchannel("A").point(lambda v: 255 if v > 20 else 0).getbbox())
    s = fit(sym, int(w * 0.46), int(h * 0.48))
    n = fit(name, int(w * 0.80), int(h * 0.20))
    gap_px = int(h * 0.07)
    top = (h - (s.height + gap_px + n.height)) // 2
    banner.paste(s, ((w - s.width) // 2, top), s)
    banner.paste(n, ((w - n.width) // 2, top + s.height + gap_px), n)
    out("drawable-xhdpi", "banner.png", banner)

    # Logo com o nome, para dentro do app (Início vazia, abertura).
    lw = 900
    out("drawable-nodpi", "logo_onzetec.png", logo.resize((lw, int(logo.height * lw / logo.width)), Image.LANCZOS))

    # Símbolo do topo do menu lateral: o mesmo do ícone.
    out("drawable-nodpi", "logo_mark.png", fit(sym, 256, 256))

    # Site: favicon, ícones do app instalável (PWA) e o símbolo do topo.
    full = art.convert("RGBA")
    for px, name in ((48, "favicon.png"), (180, "apple-touch-icon.png")):
        full.resize((px, px), Image.LANCZOS).save(os.path.join(SITE, name), optimize=True)
    for px in (192, 512):
        full.resize((px, px), Image.LANCZOS).save(os.path.join(SITE, "assets", "img", f"icon-{px}.png"), optimize=True)
    fit(sym, 280, 140).save(os.path.join(SITE, "assets", "img", "mark.webp"), quality=92)
    print("ok")


if __name__ == "__main__":
    main()
