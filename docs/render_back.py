"""
Renders docs/img/back-*.gif: a phone back in 3D perspective whose two camera rings
play Glint's effects. The effect math is a port of app/src/main/java/dev/glint/Effects.kt.

    python docs/render_back.py
"""
import colorsys
import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = os.path.join(os.path.dirname(__file__), "img")
BG = (9, 10, 14)


# ---------------------------------------------------------------- effects (port of Effects.kt)
def hsv(h, s=1.0, v=1.0):
    r, g, b = colorsys.hsv_to_rgb((h % 360) / 360, s, v)
    return (r * 255, g * 255, b * 255)


def scale(c, f):
    f = max(0.0, min(1.0, f))
    return (c[0] * f, c[1] * f, c[2] * f)


def mix(a, b, f):
    return tuple(a[i] + (b[i] - a[i]) * f for i in range(3))


def wave(t, p):
    return (1 - math.cos(2 * math.pi * (t % p) / p)) / 2


def pulse(t, c, w):
    return max(0.0, 1 - abs(t - c) / w)


def color_at(effect, base, t, speed=5):
    tt = t * (0.4 + speed * 0.16)
    if effect == "Fixo":
        return base
    if effect == "Respirar":
        return scale(base, 0.06 + 0.94 * wave(tt, 3000))
    if effect == "Batimento":
        p = tt % 1400
        return scale(base, min(1.0, 0.04 + pulse(p, 120, 90) + 0.7 * pulse(p, 380, 110)))
    if effect == "Vela":
        n = 0.55 + 0.25 * math.sin(tt / 97) + 0.12 * math.sin(tt / 41 + 1.7) + 0.08 * math.sin(tt / 13 + 4.1)
        return scale(mix(base, (255, 122, 26), 0.35), max(0.15, min(1.0, n)))
    if effect == "Maré":
        r, g, b = [x / 255 for x in base]
        h, s, v = colorsys.rgb_to_hsv(r, g, b)
        return scale(hsv(h * 360 + 28 * math.sin(tt / 900), s, v), 0.65 + 0.35 * wave(tt, 2600))
    if effect == "Aurora":
        return hsv(140 + 140 * wave(tt, 9000), 0.85, 0.55 + 0.45 * wave(tt + 1700, 3700))
    if effect == "Brasa":
        p = (tt % 2600) / 2600
        return scale(mix((255, 42, 0), base, 0.25), 0.12 + 0.88 * math.exp(-p * 5))
    if effect == "Arco-íris":
        return hsv(tt / 14)
    if effect == "Piscar":
        return base if (tt % 700) < 350 else (0, 0, 0)
    if effect == "Sirene":
        p = int(tt % 1000)
        if p < 110 or 220 <= p <= 329:
            return (255, 0, 0)
        if 500 <= p <= 609 or 720 <= p <= 829:
            return (0, 0, 255)
        return (0, 0, 0)
    raise ValueError(effect)


# ---------------------------------------------------------------- drawing
S = 2  # supersampling


def phone_back(color, w=360, h=760):
    """Flat phone back (RGBA) with lit camera rings."""
    W, H = w * S, h * S
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # body with a subtle vertical gradient
    body = Image.new("RGBA", (W, H))
    grad = np.linspace(0, 1, H)[:, None]
    top, bot = np.array([46, 49, 56]), np.array([24, 26, 31])
    arr = (top * (1 - grad) + bot * grad)[:, None, :].repeat(W, axis=1)
    body = Image.fromarray(np.dstack([arr, np.full((H, W), 255)]).astype("uint8"), "RGBA")
    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, W - 1, H - 1), radius=70 * S, fill=255)
    img.paste(body, (0, 0), mask)
    d.rounded_rectangle((0, 0, W - 1, H - 1), radius=70 * S, outline=(90, 95, 105, 255), width=3 * S)

    # camera island
    ix, iy, iw, ih = 34 * S, 34 * S, 118 * S, 214 * S
    d.rounded_rectangle((ix, iy, ix + iw, iy + ih), radius=46 * S, fill=(30, 33, 40, 255),
                        outline=(70, 74, 84, 255), width=2 * S)
    lit = max(color) > 4
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    cx = ix + iw // 2
    for cy in (iy + 58 * S, iy + 156 * S):
        R = 42 * S
        if lit:
            gd.ellipse((cx - R, cy - R, cx + R, cy + R), outline=tuple(int(c) for c in color) + (255,), width=12 * S)
        # lens
        d.ellipse((cx - R, cy - R, cx + R, cy + R), fill=(12, 13, 17, 255))
        d.ellipse((cx - R + 10 * S, cy - R + 10 * S, cx + R - 10 * S, cy + R - 10 * S), fill=(20, 24, 34, 255))
        d.ellipse((cx - 16 * S, cy - 16 * S, cx + 16 * S, cy + 16 * S), fill=(8, 9, 12, 255))
        d.ellipse((cx - 11 * S, cy - 13 * S, cx - 3 * S, cy - 5 * S), fill=(255, 255, 255, 70))
    # flash
    d.ellipse((ix + iw + 20 * S, iy + 36 * S, ix + iw + 44 * S, iy + 60 * S), fill=(60, 63, 70, 255))
    if lit:
        bloom = glow.filter(ImageFilter.GaussianBlur(14 * S))
        img = Image.alpha_composite(img, bloom)
        img = Image.alpha_composite(img, bloom)
        img = Image.alpha_composite(img, glow)
        # ring core: brighter, whiter line in the middle
        core = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        cd = ImageDraw.Draw(core)
        cc = tuple(int(c + (255 - c) * 0.55) for c in color) + (230,)
        for cy in (iy + 58 * S, iy + 156 * S):
            R = 42 * S
            cd.ellipse((cx - R + 3 * S, cy - R + 3 * S, cx + R - 3 * S, cy + R - 3 * S), outline=cc, width=4 * S)
        img = Image.alpha_composite(img, core)
    return img.resize((w, h), Image.LANCZOS), lit


def perspective_coeffs(src, dst):
    m = []
    for (x, y), (u, v) in zip(dst, src):
        m.append([x, y, 1, 0, 0, 0, -u * x, -u * y])
        m.append([0, 0, 0, x, y, 1, -v * x, -v * y])
    a = np.array(m, dtype=float)
    b = np.array(src, dtype=float).reshape(8)
    return np.linalg.solve(a, b).tolist()


def tilt(img, yaw_deg, pitch_deg=8, canvas=(640, 900)):
    """Rotate a flat card in 3D (yaw around the vertical axis) with perspective."""
    w, h = img.size
    f = 1400.0
    yaw, pitch = math.radians(yaw_deg), math.radians(pitch_deg)
    pts = []
    for x, y in [(-w / 2, -h / 2), (w / 2, -h / 2), (w / 2, h / 2), (-w / 2, h / 2)]:
        # yaw
        X, Z = x * math.cos(yaw), x * math.sin(yaw)
        # pitch
        Y, Z = y * math.cos(pitch) - Z * math.sin(pitch), y * math.sin(pitch) + Z * math.cos(pitch)
        s = f / (f + Z)
        pts.append((canvas[0] / 2 + X * s, canvas[1] / 2 - 20 + Y * s))
    coeffs = perspective_coeffs([(0, 0), (w, 0), (w, h), (0, h)], pts)
    return img.transform(canvas, Image.PERSPECTIVE, coeffs, Image.BICUBIC), pts


def font(size, bold=False):
    for name in (["segoeuib.ttf", "arialbd.ttf"] if bold else ["segoeui.ttf", "arial.ttf"]):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            pass
    return ImageFont.load_default()


def frame(effect, base, t, yaw, label=True, canvas=(640, 900)):
    c = color_at(effect, base, t)
    back, lit = phone_back(c)
    card, pts = tilt(back, yaw, canvas=canvas)
    bg = Image.new("RGBA", canvas, BG + (255,))
    # colour wash on the "table"
    if lit:
        wash = Image.new("RGBA", canvas, (0, 0, 0, 0))
        wd = ImageDraw.Draw(wash)
        x0, y0 = pts[0]
        wd.ellipse((x0 - 40, y0 - 60, x0 + 300, y0 + 340), fill=tuple(int(v) for v in c) + (70,))
        bg = Image.alpha_composite(bg, wash.filter(ImageFilter.GaussianBlur(70)))
    # soft shadow
    sh = Image.new("RGBA", canvas, (0, 0, 0, 0))
    ImageDraw.Draw(sh).ellipse((canvas[0] / 2 - 170, canvas[1] - 95, canvas[0] / 2 + 170, canvas[1] - 55), fill=(0, 0, 0, 200))
    bg = Image.alpha_composite(bg, sh.filter(ImageFilter.GaussianBlur(18)))
    bg = Image.alpha_composite(bg, card)
    if label:
        d = ImageDraw.Draw(bg)
        d.text((canvas[0] / 2, canvas[1] - 40), effect, font=font(30, True), fill=(235, 238, 245), anchor="mm")
    return bg.convert("RGB")


def save_gif(frames, path, ms):
    pal = [f.convert("P", palette=Image.ADAPTIVE, colors=200) for f in frames]
    pal[0].save(path, save_all=True, append_images=pal[1:], duration=ms, loop=0, optimize=True, disposal=2)
    print(path, os.path.getsize(path) // 1024, "KB")


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    cyan = hsv(190)
    fps, ms = 20, 50

    # hero: slow swing while cycling through a few effects
    show = [("Arco-íris", cyan), ("Respirar", hsv(275)), ("Batimento", hsv(350)), ("Aurora", cyan), ("Sirene", cyan)]
    frames, per = [], 2.6
    total = int(len(show) * per * fps)
    for i in range(total):
        t = i / fps
        eff, base = show[int(t // per)]
        yaw = 24 * math.sin(2 * math.pi * t / (len(show) * per))
        frames.append(frame(eff, base, (t % per) * 1000, yaw).resize((400, 562), Image.LANCZOS))
    save_gif(frames, os.path.join(OUT, "back-hero.gif"), ms)

    # one small loop per effect (static angle)
    effects = ["Fixo", "Respirar", "Batimento", "Vela", "Maré", "Aurora", "Brasa", "Arco-íris", "Piscar", "Sirene"]
    for eff in effects:
        fr = [frame(eff, cyan, i * ms, -16, label=True).resize((240, 338), Image.LANCZOS) for i in range(int(3.0 * fps))]
        slug = eff.lower().replace("é", "e").replace("í", "i").replace("-", "")
        save_gif(fr, os.path.join(OUT, f"fx-{slug}.gif"), ms)
