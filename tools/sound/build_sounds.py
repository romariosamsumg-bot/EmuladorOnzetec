#!/usr/bin/env python3
"""Gera os sons da interface e a música do menu do Onzetec Games (originais, GPL-3.0).

Tudo é sintetizado aqui (numpy) e codificado em Ogg Vorbis com o ffmpeg:
  app/src/main/res/raw/sfx_*.ogg   efeitos curtos (navegar, selecionar, voltar...)
  app/src/main/res/raw/music_menu.ogg   trilha do menu em loop ("arcade feliz", 32 compassos, 112 BPM)
  app/src/main/res/raw/sfx_intro.ogg    vinheta de abertura ("liga o console", ~2 s)
Uso: python3 tools/sound/build_sounds.py   (ou "... intro" / "... music" para gerar só a vinheta / só a música)
"""
import subprocess
import tempfile
import wave
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/main/res/raw"
SR = 44100


def t(dur):
    return np.arange(int(SR * dur)) / SR


def env(n, attack=0.004, release=None, curve=6.0):
    """Envelope: ataque curto e queda exponencial."""
    x = np.arange(n) / SR
    a = np.clip(x / max(attack, 1e-4), 0, 1)
    dur = n / SR
    d = np.exp(-curve * x / dur)
    if release:
        r = np.clip((dur - x) / release, 0, 1)
        d = d * r
    return a * d


def tone(freq, dur, kind="sine", duty=0.25):
    x = t(dur)
    ph = 2 * np.pi * np.cumsum(np.broadcast_to(freq, x.shape)) / SR
    if kind == "sine":
        return np.sin(ph)
    if kind == "tri":
        return 2 / np.pi * np.arcsin(np.sin(ph))
    if kind == "pulse":
        # Pulso suavizado (soma de harmônicos): som "8 bits" sem chiado.
        out = np.zeros_like(x)
        f0 = np.atleast_1d(freq).mean()
        for k in range(1, int(min(16, SR / 2 / max(f0, 1)))):
            out += np.sin(np.pi * k * duty) / k * np.cos(k * ph)
        return out / np.max(np.abs(out) + 1e-9)
    raise ValueError(kind)


def lowpass(sig, cutoff):
    """Passa-baixas de um polo (suaviza)."""
    a = np.exp(-2 * np.pi * cutoff / SR)
    out = np.empty_like(sig)
    acc = 0.0
    for i, v in enumerate(sig):
        acc = (1 - a) * v + a * acc
        out[i] = acc
    return out


def layer(*parts):
    """Soma sons de tamanhos diferentes (o menor é completado com silêncio)."""
    n = max(len(p) for p in parts)
    out = np.zeros(n)
    for p in parts:
        out[: len(p)] += p
    return out


def seq(parts, gap=0.0):
    return np.concatenate([np.concatenate([p, np.zeros(int(SR * gap))]) for p in parts])


def write(name, sig, peak=0.8, quality=4, mono=True):
    """peak=None grava o sinal como está (sem normalizar pelo pico)."""
    sig = np.asarray(sig, dtype=np.float64)
    if peak is not None:
        sig = sig / (np.max(np.abs(sig)) + 1e-9) * peak
    pcm = (sig * 32767).astype(np.int16)
    with tempfile.TemporaryDirectory() as d:
        w = Path(d) / "a.wav"
        with wave.open(str(w), "wb") as f:
            f.setnchannels(1)
            f.setsampwidth(2)
            f.setframerate(SR)
            f.writeframes(pcm.tobytes())
        dst = OUT / f"{name}.ogg"
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(w), "-c:a", "libvorbis", "-q:a", str(quality), str(dst)], check=True)
    print(dst.relative_to(ROOT), dst.stat().st_size // 1024, "KB")


def blip(freq, dur, kind="pulse", duty=0.25, curve=7.0):
    s = tone(freq, dur, kind, duty)
    return s * env(len(s), curve=curve)


def sfx():
    # Navegar: "tic" curtinho e macio.
    s = layer(blip(1760, 0.035, "sine", curve=9) * 0.6, blip(3520, 0.02, "sine", curve=12) * 0.15)
    write("sfx_move", s, peak=0.45)
    # Selecionar: duas notas subindo (Mi → Si).
    write("sfx_select", seq([blip(659.3, 0.05), blip(987.8, 0.09)]), peak=0.6)
    # Voltar: duas notas descendo.
    write("sfx_back", seq([blip(880, 0.045, duty=0.5), blip(587.3, 0.08, duty=0.5)]), peak=0.5)
    # Batida na borda (não há para onde ir): grave e abafado.
    s = tone(np.linspace(180, 90, int(SR * 0.07)), 0.07, "sine") * env(int(SR * 0.07), curve=8)
    write("sfx_bump", s, peak=0.55)
    # Ligar / desligar.
    write("sfx_toggle_on", seq([blip(784, 0.04, "tri"), blip(1175, 0.07, "tri")]), peak=0.55)
    write("sfx_toggle_off", seq([blip(1175, 0.04, "tri"), blip(784, 0.07, "tri")]), peak=0.5)
    # Abrir o jogo: varredura subindo + acorde brilhante.
    sweep = tone(np.geomspace(220, 1760, int(SR * 0.28)), 0.28, "pulse", 0.125) * np.linspace(0.2, 1, int(SR * 0.28))
    chord = layer(*[blip(f, 0.45, "tri", curve=5) for f in (1046.5, 1318.5, 1568.0)]) / 3
    write("sfx_launch", seq([sweep * 0.5, chord]), peak=0.7)
    # Sucesso (salvou, print, highlight): arpejo Dó-Mi-Sol-Dó.
    write("sfx_success", seq([blip(f, 0.07, "tri") for f in (523.3, 659.3, 784.0)] + [blip(1046.5, 0.18, "tri", curve=5)]), peak=0.6)
    # Erro: dois "bzz" graves.
    write("sfx_error", seq([blip(155.6, 0.09, duty=0.5, curve=3), blip(130.8, 0.14, duty=0.5, curve=3)], gap=0.03), peak=0.55)


# ------------------------------------------------------------------ música

NOTE = {n: i for i, n in enumerate(["C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"])}


def hz(name):
    """'A3' → 220 Hz."""
    n, o = name[:-1], int(name[-1])
    return 440.0 * 2 ** ((NOTE[n] + 12 * (o + 1) - 69) / 12)


# ------------------------------------------------------------------ música do menu ("arcade feliz")

class Track:
    """Faixa em tempos (beats); a cauda que passa do fim volta para o início (loop sem emenda)."""

    def __init__(self, bpm, bars):
        self.beat = 60 / bpm
        self.total = int(SR * self.beat * 4 * bars)
        self.mix = np.zeros(self.total + SR * 4)

    def add(self, sig, beat_pos, gain):
        i = int(beat_pos * self.beat * SR)
        n = min(len(sig), len(self.mix) - i)
        if n > 0:
            self.mix[i:i + n] += sig[:n] * gain

    def loop(self):
        out = self.mix[:self.total].copy()
        out[: len(self.mix) - self.total] += self.mix[self.total:]
        return out


def held(freq, dur, kind="tri", duty=0.25, attack=0.01, release=0.08, vib=0.0, curve=1.5):
    """Nota sustentada (melodia): ataque, leve queda, soltura e vibrato depois de 150 ms."""
    n = int(SR * dur)
    x = np.arange(n) / SR
    f = freq * (1 + vib * np.sin(2 * np.pi * 5.5 * x) * np.clip((x - 0.15) / 0.2, 0, 1))
    s = tone(f, dur, kind, duty)
    e = np.clip(x / attack, 0, 1) * np.exp(-curve * x / max(dur, 0.1)) * np.clip((dur - x) / release, 0, 1)
    return s * e


def echo(sig, beat, taps=((0.75, 0.32), (1.5, 0.14))):
    out = sig.copy()
    for d, g in taps:
        k = int(d * beat * SR)
        out[k:] += sig[:-k] * g
    return out


def pad(tr, start, notes, beats, gain, kind="tri", cutoff=1600):
    dur = beats * tr.beat
    s = np.zeros(int(SR * dur))
    for nm in notes:
        for det in (-0.1, 0.1):
            s += tone(hz(nm) * 2 ** (det / 12), dur, kind)
    x = t(dur)
    s *= np.clip(x / 0.5, 0, 1) * np.clip((dur - x) / 0.4, 0, 1)
    tr.add(lowpass(s, cutoff), start, gain)


def hat(tr, pos, gain, seed, length=0.03, bright=6000):
    rng = np.random.default_rng(seed)
    n = int(SR * length)
    h = rng.standard_normal(n) * env(n, curve=10)
    tr.add(h - lowpass(h, bright), pos, gain)


def kick(tr, pos, gain):
    d = 0.22
    n = int(SR * d)
    tr.add(tone(np.geomspace(140, 45, n), d, "sine") * env(n, attack=0.002, curve=5), pos, gain)


def snare(tr, pos, gain, seed):
    n = int(SR * 0.14)
    s = np.random.default_rng(seed).standard_normal(n) * env(n, curve=7)
    tr.add(lowpass(s, 4500) + 0.4 * tone(190, 0.14, "tri") * env(n, curve=9), pos, gain)


def melody(tr, bar0, notes, gain, octave=1, **kw):
    """notes: (tempo dentro das 8 barras, nota, duração em tempos)."""
    lead = np.zeros(int(SR * tr.beat * 4 * 8) + SR * 2)
    for b, nm, d in notes:
        s = held(hz(nm) * octave, d * tr.beat * 0.95, **kw)
        i = int(b * tr.beat * SR)
        lead[i:i + len(s)] += s
    tr.add(echo(lead, tr.beat), bar0 * 4, gain)


# Tema do Onzetec: nasce da vinheta (subida Lá-Ré-Fá# e o acorde de Ré maior).
THEME_A = [  # D Bm G A | D Bm G A
    (0, "A4", 1), (1, "D5", 1), (2, "F#5", 2),
    (4, "E5", 1), (5, "D5", 1), (6, "B4", 2),
    (8, "D5", 1.5), (9.5, "B4", 0.5), (10, "G4", 1), (11, "A4", 1),
    (12, "A4", 3),
    (16, "A4", 1), (17, "D5", 1), (18, "F#5", 1), (19, "A5", 1),
    (20, "B5", 2), (22, "A5", 1), (23, "F#5", 1),
    (24, "G5", 1), (25, "F#5", 1), (26, "E5", 1), (27, "D5", 1),
    (28, "E5", 2), (30, "C#5", 2),
]
THEME_B = [  # Em G Bm A | Em G Bm A
    (0, "G5", 2), (2, "F#5", 2),
    (4, "D5", 4),
    (8, "F#5", 2), (10, "E5", 1), (11, "D5", 1),
    (12, "C#5", 2), (14, "E5", 2),
    (16, "G5", 1.5), (17.5, "A5", 0.5), (18, "B5", 2),
    (20, "A5", 2), (22, "F#5", 2),
    (24, "D5", 1), (25, "E5", 1), (26, "F#5", 2),
    (28, "E5", 3), (31, "A4", 1),
]
CHORDS = {"D": ("D3", ["D4", "F#4", "A4"]), "Bm": ("B2", ["B3", "D4", "F#4"]), "G": ("G2", ["G3", "B3", "D4"]),
          "A": ("A2", ["A3", "C#4", "E4"]), "Em": ("E3", ["E4", "G4", "B4"])}
PROG_A = ["D", "Bm", "G", "A"] * 2
PROG_B = ["Em", "G", "Bm", "A"] * 2
MUSIC_RMS = 0.1125  # mesmo volume médio da trilha anterior (o volume do app continua valendo igual)


def music():
    """"Arcade feliz": Ré maior (o tom da vinheta), 112 BPM, 32 compassos (~69 s) em A / A+tema / B+tema / A+tema
    uma oitava acima. Bateria leve, baixo em oitavas e arpejo em pulso."""
    tr = Track(112, 32)
    plan = [(PROG_A, None), (PROG_A, THEME_A), (PROG_B, THEME_B), (PROG_A, THEME_A)]
    for sec, (prog, theme) in enumerate(plan):
        for i, c in enumerate(prog):
            bar = sec * 8 + i
            root, notes3 = CHORDS[c]
            pad(tr, bar * 4, notes3, 4, 0.03)
            for k in range(8):
                f = hz(root) * (2 if k % 2 else 1)
                tr.add(blip(f, tr.beat / 2 * 0.9, "pulse", 0.5, curve=4), bar * 4 + k / 2, 0.14)
            notes = notes3 + [notes3[1]]
            for k in range(16):
                tr.add(blip(hz(notes[(k * 3) % 4]) * 2, tr.beat / 4 * 0.9, "pulse", 0.125, curve=7), bar * 4 + k / 4, 0.03)
            for b in (0, 2):
                kick(tr, bar * 4 + b, 0.35)
            if sec > 0:
                kick(tr, bar * 4 + 2.5, 0.2)
            for b in (1, 3):
                snare(tr, bar * 4 + b, 0.12, bar * 5 + b)
            for k in range(8):
                hat(tr, bar * 4 + k / 2, 0.04 if k % 2 else 0.025, bar * 11 + k)
        if theme:
            melody(tr, sec * 8, theme, 0.11, octave=2 if sec == 3 else 1, kind="pulse", duty=0.25, vib=0.003, curve=2.5)
    sig = lowpass(tr.loop(), 8000)
    sig *= MUSIC_RMS / (np.sqrt(np.mean(sig ** 2)) + 1e-9)
    over = np.abs(sig) > 0.8  # picos raros: arredonda em vez de cortar
    sig[over] = np.sign(sig[over]) * (0.8 + 0.15 * np.tanh((np.abs(sig[over]) - 0.8) / 0.15))
    write("music_menu", sig, peak=None, quality=3)


# ------------------------------------------------------------------ vinheta de abertura

def place(total, items):
    """Mistura (início em s, som, ganho) numa faixa de [total] segundos."""
    mix = np.zeros(int(SR * total))
    for start, sig, gain in items:
        i = int(start * SR)
        n = min(len(sig), len(mix) - i)
        mix[i:i + n] += sig[:n] * gain
    return mix


def boom(dur=0.7, f0=150, f1=45):
    """Impacto grave com a oitava junto (aparece até em alto-falante pequeno de TV)."""
    n = int(SR * dur)
    f = np.geomspace(f0, f1, n)
    s = tone(f, dur, "sine") + 0.35 * tone(f * 2, dur, "sine")
    click = lowpass(np.random.default_rng(1).standard_normal(int(SR * 0.012)), 2500) * 3
    return layer(s * env(n, attack=0.002, curve=4.5), click)


def chord(notes, dur, kind="tri", curve=3.2, detune=0.1):
    out = np.zeros(int(SR * dur))
    for nm in notes:
        for d in (-detune, detune):
            out += tone(hz(nm) * 2 ** (d / 12), dur, kind)
    return out * env(len(out), attack=0.004, curve=curve) / (2 * len(notes))


def sparkle(notes, step=0.045, each=0.25):
    return place(step * len(notes) + each, [(i * step, blip(hz(n), each, "sine", curve=6), 0.9 ** i) for i, n in enumerate(notes)])


def intro():
    """"Liga o console" (~2 s): o zumbido da TV de tubo ligando, um estalo aos 0,5 s e o acorde de Ré maior.
    O app sincroniza o salto do logo com o estalo (IntroSound.HIT_MS)."""
    dur = 0.5
    n = int(SR * dur)
    noise = np.random.default_rng(7).standard_normal(n)
    mixw = np.linspace(0, 1, n) ** 2
    whoosh = (lowpass(noise, 600) * (1 - mixw) + lowpass(noise, 5000) * mixw * 0.5) * np.linspace(0.05, 1, n) ** 1.5
    rise = tone(np.geomspace(110, 880, n), dur, "pulse", 0.125) * np.linspace(0, 1, n) ** 2
    hit = dur
    sig = place(2.1, [
        (0.00, whoosh, 0.5),
        (0.00, rise, 0.18),
        (hit, boom(0.7), 0.9),
        (hit, chord(["D4", "F#4", "A4", "D5"], 1.5), 1.0),
        (hit, blip(hz("D6"), 0.4, "pulse", 0.25, curve=5), 0.2),
        (hit + 0.1, sparkle(["A6", "D7", "F#7"], step=0.06), 0.22),
    ])
    fade = int(SR * 0.25)
    sig[-fade:] *= np.linspace(1, 0, fade)
    write("sfx_intro", lowpass(sig, 9000), peak=0.85, quality=5)


if __name__ == "__main__":
    import sys
    OUT.mkdir(parents=True, exist_ok=True)
    # "intro": só a vinheta; "music": só a música do menu (não regravam os outros sons).
    if sys.argv[1:] == ["intro"]:
        intro()
    elif sys.argv[1:] == ["music"]:
        music()
    else:
        sfx()
        music()
        intro()
