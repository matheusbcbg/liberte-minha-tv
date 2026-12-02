#!/opt/homebrew/bin/python3
"""Generates crisp 768x432 (16:9) studio device/console artwork for HDMI inputs.

Usage: /opt/homebrew/bin/python3 tools/make_hdmi_art.py
"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT_PATH = os.path.join(ROOT, "app", "assets", "fonts", "InterVariable.ttf")
OUT_DIR = os.path.join(ROOT, "app", "assets", "hdmi")

W, H = 768, 432
S = 2  # 2x supersampling -> 1536x864 downsampled with LANCZOS to 768x432
CW, CH = W * S, H * S


def load_font(px, weight=700):
    f = ImageFont.truetype(FONT_PATH, px)
    try:
        axes = f.get_variation_axes()
        values = []
        for a in axes:
            name = a["name"] if isinstance(a["name"], str) else a["name"].decode()
            if "eight" in name:
                values.append(weight)
            elif "ptical" in name:
                values.append(32)
            else:
                values.append(a.get("default", 0))
        f.set_variation_by_axes(values)
    except Exception:
        pass
    return f


def studio_backdrop(accent_rgb, secondary_rgb=None, glow_center=(0.5, 0.38)):
    """Smooth dark studio backdrop with signature radial lighting & clean lower third."""
    gw, gh = 192, 108
    base = Image.new("RGBA", (gw, gh), (13, 14, 19, 255))
    px = base.load()
    ar, ag, ab = accent_rgb
    sr, sg, sb = secondary_rgb if secondary_rgb else accent_rgb
    gx, gy = glow_center[0] * gw, glow_center[1] * gh
    for y in range(gh):
        dy = (y - gy) / gh
        vy = y / (gh - 1)
        for x in range(gw):
            dx = (x - gx) / gw
            dist = math.sqrt(dx * dx * 1.1 + dy * dy * 1.6)
            glow = max(0.0, 1.0 - dist * 1.38) ** 2.0
            rim = max(0.0, 1.0 - math.sqrt(((x / gw) - 0.5) ** 2 + ((y / gh) - 0.10) ** 2) * 1.7) ** 2.3
            # Keep bottom 25% darker so AppTiles bottom label always reads effortlessly
            vignette = 1.0 - 0.52 * (vy ** 1.4)
            t = x / (gw - 1)
            mix_r = ar * (1.0 - t * 0.45) + sr * (t * 0.45)
            mix_g = ag * (1.0 - t * 0.45) + sg * (t * 0.45)
            mix_b = ab * (1.0 - t * 0.45) + sb * (t * 0.45)
            r = int(min(255, (14 + mix_r * (0.48 * glow + 0.16 * rim)) * vignette))
            g = int(min(255, (15 + mix_g * (0.48 * glow + 0.16 * rim)) * vignette))
            b = int(min(255, (20 + mix_b * (0.48 * glow + 0.16 * rim)) * vignette))
            px[x, y] = (r, g, b, 255)
    img = base.resize((CW, CH), Image.BICUBIC)
    overlay = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    od.ellipse((int(CW * 0.14), int(CH * 0.56), int(CW * 0.86), int(CH * 0.72)),
               fill=(ar, ag, ab, 42))
    overlay = overlay.filter(ImageFilter.GaussianBlur(28 * S))
    img.alpha_composite(overlay)
    return img


def compose_layer(canvas, draw_fn, blur=0):
    layer = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
    draw_fn(ImageDraw.Draw(layer))
    if blur > 0:
        layer = layer.filter(ImageFilter.GaussianBlur(blur * S))
    canvas.alpha_composite(layer)


def draw_gamepad_silhouette(d, gx, gy, body_fill, outline_col, accent_col, scale=1.0):
    """Sculpted controller silhouette with seamless angled grips."""
    s = scale
    # Left & right angled grips anchored smoothly inside body corners
    d.polygon([
        (gx - 76 * s, gy - 8 * s),
        (gx - 38 * s, gy - 14 * s),
        (gx - 46 * s, gy + 32 * s),
        (gx - 76 * s, gy + 54 * s),
        (gx - 94 * s, gy + 38 * s),
    ], fill=body_fill)
    d.polygon([
        (gx + 76 * s, gy - 8 * s),
        (gx + 38 * s, gy - 14 * s),
        (gx + 46 * s, gy + 32 * s),
        (gx + 76 * s, gy + 54 * s),
        (gx + 94 * s, gy + 38 * s),
    ], fill=body_fill)
    d.rounded_rectangle((gx - 84 * s, gy - 38 * s, gx + 84 * s, gy + 28 * s),
                        radius=int(32 * s), fill=body_fill, outline=outline_col, width=max(2, int(3 * s)))
    # Thumbsticks
    d.ellipse((gx - 62 * s, gy - 18 * s, gx - 38 * s, gy + 6 * s), fill=(18, 20, 26, 255), outline=accent_col, width=2)
    d.ellipse((gx + 38 * s, gy - 18 * s, gx + 62 * s, gy + 6 * s), fill=(18, 20, 26, 255), outline=accent_col, width=2)


def draw_badge(canvas, text, accent_rgb, y_frac=0.675, size=24):
    """Subtle translucent dark glass badge, cleanly above the AppTiles bottom label zone."""
    def _draw(d):
        f = load_font(size * S, 680)
        box = d.textbbox((0, 0), text, font=f)
        tw, th = box[2] - box[0], box[3] - box[1]
        pad_x, pad_y = 20 * S, 9 * S
        bw, bh = tw + 2 * pad_x, th + 2 * pad_y
        cx, cy = CW // 2, int(CH * y_frac)
        rect = (cx - bw // 2, cy - bh // 2, cx + bw // 2, cy + bh // 2)
        ar, ag, ab = accent_rgb
        d.rounded_rectangle(
            rect,
            radius=bh // 2,
            fill=(16, 18, 24, 195),
            outline=(ar, ag, ab, 170),
            width=max(2, S),
        )
        d.text((cx - tw // 2 - box[0], cy - th // 2 - box[1]), text, font=f, fill=(245, 246, 250, 240))
    compose_layer(canvas, _draw)


def draw_ps5(img):
    cx, cy = CW * 0.47, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 125, cy - 225, cx + 125, cy + 195), radius=48, fill=(0, 128, 235, 130)),
    ), blur=34)
    compose_layer(img, lambda d: (
        d.ellipse((cx - 170, cy + 158, cx + 170, cy + 198), fill=(0, 0, 0, 165)),
    ), blur=8)

    def _draw(d):
        # Glossy obsidian inner core
        d.polygon([
            (cx - 72, cy - 196),
            (cx + 72, cy - 196),
            (cx + 54, cy + 172),
            (cx - 54, cy + 172),
        ], fill=(18, 21, 29, 255))
        # Twin PlayStation blue LED light bars
        for side in (-1, 1):
            d.polygon([
                (cx + side * 66, cy - 186),
                (cx + side * 56, cy - 186),
                (cx + side * 44, cy + 150),
                (cx + side * 53, cy + 150),
            ], fill=(0, 174, 255, 255))
        # Left & right sculpted white shell fins
        d.polygon([
            (cx - 118, cy - 212),
            (cx - 64, cy - 192),
            (cx - 48, cy + 172),
            (cx - 94, cy + 172),
            (cx - 112, cy - 35),
        ], fill=(240, 243, 250, 255), outline=(255, 255, 255, 255))
        d.polygon([
            (cx + 118, cy - 212),
            (cx + 64, cy - 192),
            (cx + 48, cy + 172),
            (cx + 94, cy + 172),
            (cx + 112, cy - 35),
        ], fill=(224, 229, 239, 255), outline=(245, 247, 252, 255))
        # Base stand
        d.rounded_rectangle((cx - 116, cy + 162, cx + 116, cy + 186), radius=12, fill=(28, 32, 40, 255), outline=(90, 102, 122, 160), width=2)
        # Sculpted DualSense beside it
        gx, gy = cx + 225, cy + 90
        draw_gamepad_silhouette(d, gx, gy, (235, 239, 248, 255), (255, 255, 255, 200), (0, 168, 255, 255), scale=0.88)
        d.rounded_rectangle((gx - 30, gy - 28, gx + 30, gy + 8), radius=8, fill=(22, 26, 34, 255), outline=(0, 174, 255, 220), width=3)
    compose_layer(img, _draw)
    draw_badge(img, "PLAYSTATION 5", (0, 168, 255), y_frac=0.675, size=21)


def draw_switch2(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 320, cy - 125, cx - 175, cy + 125), radius=50, fill=(0, 200, 255, 120)),
        gd.rounded_rectangle((cx + 175, cy - 125, cx + 320, cy + 125), radius=50, fill=(255, 75, 62, 120)),
    ), blur=30)

    def _draw(d):
        # Matte charcoal body
        d.rounded_rectangle((cx - 310, cy - 130, cx + 310, cy + 130), radius=60, fill=(30, 33, 40, 255), outline=(95, 104, 120, 130), width=3)
        # Left cyan & right coral-red magnetic Joy-Con 2 inner rails
        d.rounded_rectangle((cx - 298, cy - 118, cx - 194, cy + 118), radius=50, fill=(38, 42, 51, 255))
        d.rounded_rectangle((cx - 208, cy - 104, cx - 193, cy + 104), radius=7, fill=(0, 205, 255, 255))
        d.rounded_rectangle((cx + 194, cy - 118, cx + 298, cy + 118), radius=50, fill=(38, 42, 51, 255))
        d.rounded_rectangle((cx + 193, cy - 104, cx + 208, cy + 104), radius=7, fill=(255, 76, 62, 255))
        # Sticks & C-button detail
        d.ellipse((cx - 270, cy - 64, cx - 228, cy - 22), fill=(20, 22, 28, 255), outline=(0, 205, 255, 210), width=4)
        d.ellipse((cx + 228, cy + 10, cx + 270, cy + 52), fill=(20, 22, 28, 255), outline=(255, 76, 62, 210), width=4)
        for dy in (-50, -30, -10):
            d.ellipse((cx + 242, cy + dy, cx + 256, cy + dy + 13), fill=(185, 192, 205, 230))
        # Center screen
        d.rounded_rectangle((cx - 182, cy - 108, cx + 182, cy + 108), radius=18, fill=(13, 15, 21, 255), outline=(72, 78, 92, 150), width=3)
        f2 = load_font(112, 820)
        b = d.textbbox((0, 0), "2", font=f2)
        d.text((cx - (b[2] - b[0]) // 2 - b[0], cy - (b[3] - b[1]) // 2 - b[1] - 4), "2", font=f2, fill=(245, 247, 250, 245))
    compose_layer(img, _draw)
    draw_badge(img, "SWITCH 2", (255, 90, 75), y_frac=0.675, size=22)


def draw_switch1(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 300, cy - 120, cx - 160, cy + 120), radius=50, fill=(0, 180, 245, 125)),
        gd.rounded_rectangle((cx + 160, cy - 120, cx + 300, cy + 120), radius=50, fill=(245, 45, 55, 125)),
    ), blur=30)

    def _draw(d):
        d.rounded_rectangle((cx - 282, cy - 118, cx - 162, cy + 118), radius=52, fill=(0, 178, 240, 255))
        d.rounded_rectangle((cx + 162, cy - 118, cx + 282, cy + 118), radius=52, fill=(245, 52, 60, 255))
        d.rectangle((cx - 174, cy - 118, cx + 174, cy + 118), fill=(26, 28, 34, 255))
        d.rounded_rectangle((cx - 160, cy - 102, cx + 160, cy + 102), radius=14, fill=(12, 14, 18, 255), outline=(65, 70, 82, 140), width=2)
        d.ellipse((cx - 242, cy - 62, cx - 202, cy - 22), fill=(28, 32, 40, 255))
        d.ellipse((cx + 202, cy + 12, cx + 242, cy + 52), fill=(28, 32, 40, 255))
        for dx, dy in ((0, -18), (-16, -2), (16, -2), (0, 14)):
            d.ellipse((cx - 228 + dx, cy + 28 + dy, cx - 216 + dx, cy + 40 + dy), fill=(22, 26, 32, 255))
            d.ellipse((cx + 216 + dx, cy - 46 + dy, cx + 228 + dx, cy - 34 + dy), fill=(22, 26, 32, 255))
        # Iconic split Joy-Con mark inside screen
        d.rounded_rectangle((cx - 44, cy - 44, cx - 6, cy + 44), radius=15, fill=(245, 245, 247, 240))
        d.rounded_rectangle((cx + 6, cy - 44, cx + 44, cy + 44), radius=15, outline=(245, 245, 247, 240), width=8)
        d.ellipse((cx - 31, cy - 23, cx - 17, cy - 9), fill=(12, 14, 18, 255))
        d.ellipse((cx + 17, cy + 5, cx + 33, cy + 21), fill=(245, 245, 247, 240))
    compose_layer(img, _draw)
    draw_badge(img, "NINTENDO SWITCH", (245, 65, 75), y_frac=0.675, size=20)


def draw_xbox(img):
    cx, cy = CW * 0.47, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.ellipse((cx - 120, cy - 210, cx + 120, cy - 70), fill=(20, 195, 72, 150)),
    ), blur=32)
    compose_layer(img, lambda d: (
        d.ellipse((cx - 140, cy + 154, cx + 140, cy + 190), fill=(0, 0, 0, 165)),
    ), blur=8)

    def _draw(d):
        d.polygon([(cx - 102, cy - 166), (cx + 46, cy - 184), (cx + 46, cy + 168), (cx - 102, cy + 160)],
                  fill=(27, 30, 34, 255))
        d.polygon([(cx + 46, cy - 184), (cx + 110, cy - 156), (cx + 110, cy + 156), (cx + 46, cy + 168)],
                  fill=(18, 21, 25, 255))
        d.polygon([(cx - 102, cy - 166), (cx - 34, cy - 196), (cx + 110, cy - 156), (cx + 46, cy - 184)],
                  fill=(26, 158, 60, 235))
        bx, by = cx - 56, cy - 110
        d.ellipse((bx - 21, by - 21, bx + 21, by + 21), fill=(238, 248, 240, 255))
        d.line((bx - 12, by - 12, bx + 12, by + 12), fill=(16, 124, 16, 255), width=6)
        d.line((bx + 12, by - 12, bx - 12, by + 12), fill=(16, 124, 16, 255), width=6)
        d.rounded_rectangle((cx - 84, cy + 28, cx - 76, cy + 122), radius=4, fill=(10, 12, 15, 255))
        # Sculpted Xbox controller beside monolith
        gx, gy = cx + 215, cy + 90
        draw_gamepad_silhouette(d, gx, gy, (36, 40, 46, 255), (46, 204, 64, 190), (46, 204, 64, 230), scale=0.88)
        d.ellipse((gx - 11, gy - 26, gx + 11, gy - 4), fill=(46, 215, 85, 255))
    compose_layer(img, _draw)
    draw_badge(img, "XBOX", (46, 204, 64), y_frac=0.675, size=22)


def draw_pc(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 260, cy - 135, cx + 80, cy + 75), radius=30, fill=(0, 128, 224, 130)),
        gd.rounded_rectangle((cx + 120, cy - 150, cx + 285, cy + 135), radius=24, fill=(56, 189, 248, 115)),
    ), blur=32)

    def _draw(d):
        d.rectangle((cx - 105, cy + 72, cx - 75, cy + 124), fill=(48, 54, 66, 255))
        d.rounded_rectangle((cx - 165, cy + 118, cx - 15, cy + 132), radius=7, fill=(68, 76, 92, 255))
        d.rounded_rectangle((cx - 272, cy - 134, cx + 92, cy + 78), radius=16, fill=(22, 26, 34, 255), outline=(115, 130, 155, 175), width=3)
        d.rounded_rectangle((cx - 259, cy - 121, cx + 79, cy + 65), radius=10, fill=(10, 24, 46, 255))
        wx, wy = cx - 90, cy - 28
        ps, gap = 40, 8
        d.rounded_rectangle((wx - ps - gap // 2, wy - ps - gap // 2, wx - gap // 2, wy - gap // 2), radius=5, fill=(0, 164, 239, 255))
        d.rounded_rectangle((wx + gap // 2, wy - ps - gap // 2, wx + ps + gap // 2, wy - gap // 2), radius=5, fill=(56, 189, 248, 255))
        d.rounded_rectangle((wx - ps - gap // 2, wy + gap // 2, wx - gap // 2, wy + ps + gap // 2), radius=5, fill=(14, 165, 233, 255))
        d.rounded_rectangle((wx + gap // 2, wy + gap // 2, wx + ps + gap // 2, wy + ps + gap // 2), radius=5, fill=(96, 165, 250, 255))
        tx0, ty0, tx1, ty1 = cx + 130, cy - 148, cx + 276, cy + 132
        d.rounded_rectangle((tx0, ty0, tx1, ty1), radius=16, fill=(26, 30, 38, 255), outline=(92, 105, 128, 170), width=3)
        d.rounded_rectangle((tx0 + 16, ty0 + 16, tx1 - 16, ty1 - 16), radius=10, fill=(14, 18, 26, 255), outline=(0, 155, 240, 150), width=2)
        for fy in (ty0 + 68, ty0 + 142, ty0 + 216):
            fcx = (tx0 + tx1) // 2
            d.ellipse((fcx - 30, fy - 30, fcx + 30, fy + 30), outline=(56, 189, 248, 230), width=5)
            d.ellipse((fcx - 9, fy - 9, fcx + 9, fy + 9), fill=(145, 220, 255, 240))
    compose_layer(img, _draw)
    draw_badge(img, "WINDOWS PC", (56, 189, 248), y_frac=0.675, size=21)


def draw_steam_deck(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 185, cy - 105, cx + 185, cy + 105), radius=24, fill=(26, 159, 255, 130)),
    ), blur=30)

    def _draw(d):
        d.rounded_rectangle((cx - 326, cy - 122, cx + 326, cy + 122), radius=56, fill=(32, 35, 42, 255), outline=(88, 96, 112, 145), width=3)
        d.rounded_rectangle((cx - 178, cy - 100, cx + 178, cy + 100), radius=16, fill=(11, 20, 34, 255), outline=(26, 159, 255, 160), width=3)
        d.ellipse((cx - 48, cy - 48, cx + 48, cy + 48), outline=(26, 159, 255, 255), width=10)
        d.ellipse((cx + 6, cy - 26, cx + 32, cy), fill=(225, 240, 255, 255))
        d.line((cx - 46, cy + 26, cx + 19, cy - 13), fill=(225, 240, 255, 255), width=12)
        d.ellipse((cx - 264, cy - 68, cx - 220, cy - 24), fill=(18, 20, 26, 255), outline=(95, 108, 128, 175), width=3)
        d.ellipse((cx + 220, cy - 68, cx + 264, cy - 24), fill=(18, 20, 26, 255), outline=(95, 108, 128, 175), width=3)
        d.rounded_rectangle((cx - 266, cy + 4, cx - 216, cy + 54), radius=10, fill=(22, 25, 31, 255), outline=(72, 82, 96, 155), width=2)
        d.rounded_rectangle((cx + 216, cy + 4, cx + 266, cy + 54), radius=10, fill=(22, 25, 31, 255), outline=(72, 82, 96, 155), width=2)
    compose_layer(img, _draw)
    draw_badge(img, "STEAM DECK", (56, 180, 255), y_frac=0.675, size=21)


def draw_apple_tv(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 205, cy - 105, cx + 85, cy + 120), radius=48, fill=(180, 190, 210, 85)),
    ), blur=32)

    def _draw(d):
        d.rounded_rectangle((cx - 204, cy - 96, cx + 68, cy + 116), radius=44, fill=(24, 25, 29, 255), outline=(128, 134, 148, 175), width=3)
        d.rounded_rectangle((cx - 190, cy - 82, cx + 54, cy + 102), radius=34, fill=(17, 18, 22, 255))
        f_tv = load_font(86, 760)
        b = d.textbbox((0, 0), "tv", font=f_tv)
        bx, by = cx - 68 - (b[2] - b[0]) // 2 - b[0], cy + 8 - (b[3] - b[1]) // 2 - b[1]
        d.text((bx, by), "tv", font=f_tv, fill=(238, 241, 248, 240))
        rx0, ry0, rx1, ry1 = cx + 116, cy - 138, cx + 200, cy + 132
        d.rounded_rectangle((rx0, ry0, rx1, ry1), radius=24, fill=(195, 200, 210, 255), outline=(238, 242, 248, 230), width=2)
        d.ellipse((rx0 + 13, ry0 + 16, rx1 - 13, ry0 + 72), fill=(36, 38, 44, 255), outline=(95, 100, 110, 170), width=2)
        d.ellipse((rx0 + 27, ry0 + 30, rx1 - 27, ry0 + 58), fill=(22, 24, 28, 255))
        for i in range(3):
            yy = ry0 + 90 + i * 31
            d.ellipse((rx0 + 16, yy, rx0 + 35, yy + 19), fill=(36, 38, 44, 255))
            d.ellipse((rx1 - 35, yy, rx1 - 16, yy + 19), fill=(36, 38, 44, 255))
    compose_layer(img, _draw)
    draw_badge(img, "APPLE TV", (180, 185, 198), y_frac=0.675, size=21)


def draw_streaming(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 205, cy - 115, cx + 205, cy + 115), radius=48, fill=(94, 92, 230, 145)),
    ), blur=34)

    def _draw(d):
        d.rounded_rectangle((cx - 168, cy - 116, cx - 102, cy - 66), radius=10, fill=(190, 198, 212, 255))
        d.rounded_rectangle((cx - 204, cy - 76, cx - 64, cy + 116), radius=44, fill=(32, 34, 48, 255), outline=(129, 140, 248, 185), width=3)
        px, py = cx - 134, cy + 20
        d.polygon([(px - 17, py - 23), (px - 17, py + 23), (px + 25, py)], fill=(245, 245, 255, 245))
        rx0, ry0, rx1, ry1 = cx + 48, cy - 130, cx + 154, cy + 128
        d.rounded_rectangle((rx0, ry0, rx1, ry1), radius=40, fill=(40, 42, 58, 255), outline=(129, 140, 248, 175), width=3)
        d.ellipse((rx0 + 21, ry0 + 22, rx1 - 21, ry0 + 86), fill=(24, 25, 36, 255), outline=(165, 180, 252, 175), width=3)
        d.ellipse((rx0 + 38, ry0 + 39, rx1 - 38, ry0 + 69), fill=(94, 92, 230, 255))
        d.rounded_rectangle((rx0 + 28, ry0 + 106, rx1 - 28, ry0 + 130), radius=11, fill=(65, 68, 92, 255))
    compose_layer(img, _draw)
    draw_badge(img, "STREAMING", (130, 132, 250), y_frac=0.675, size=21)


def draw_soundbar(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 310, cy + 15, cx + 310, cy + 115), radius=40, fill=(255, 159, 10, 130)),
    ), blur=30)

    def _draw(d):
        for r, a in ((92, 215), (138, 160), (184, 105)):
            d.arc((cx - r, cy - 55 - r // 2, cx + r, cy - 55 + r), start=215, end=325, fill=(255, 182, 52, a), width=7)
        d.rounded_rectangle((cx - 332, cy + 18, cx + 332, cy + 112), radius=32, fill=(28, 30, 36, 255), outline=(128, 132, 144, 165), width=3)
        d.rounded_rectangle((cx - 310, cy + 34, cx + 310, cy + 96), radius=20, fill=(18, 20, 24, 255))
        for dx in (-216, -108, 0, 108, 216):
            d.ellipse((cx + dx - 21, cy + 44, cx + dx + 21, cy + 86), outline=(82, 86, 98, 210), width=4)
        d.rounded_rectangle((cx - 28, cy + 100, cx + 28, cy + 106), radius=3, fill=(255, 179, 64, 255))
    compose_layer(img, _draw)
    draw_badge(img, "AUDIO · eARC", (255, 175, 45), y_frac=0.675, size=21)


def draw_cable(img):
    cx, cy = CW * 0.5, CH * 0.37
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 250, cy - 30, cx + 250, cy + 95), radius=30, fill=(48, 176, 199, 135)),
    ), blur=30)

    def _draw(d):
        for r, a in ((80, 220), (122, 155)):
            d.arc((cx - r, cy - 82 - r // 2, cx + r, cy - 82 + r), start=215, end=325, fill=(56, 210, 232, a), width=7)
        d.rounded_rectangle((cx - 262, cy - 10, cx + 262, cy + 100), radius=24, fill=(26, 30, 38, 255), outline=(90, 195, 220, 165), width=3)
        d.rounded_rectangle((cx - 234, cy + 14, cx + 234, cy + 76), radius=14, fill=(14, 18, 24, 255))
        d.ellipse((cx - 202, cy + 36, cx - 182, cy + 56), fill=(48, 209, 88, 255))
        f_ch = load_font(36, 700)
        d.text((cx - 150, cy + 24), "HD  1080p", font=f_ch, fill=(100, 220, 240, 240))
    compose_layer(img, _draw)
    draw_badge(img, "TV DECODER", (56, 200, 225), y_frac=0.675, size=21)


def draw_mac(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 230, cy - 135, cx + 230, cy + 100), radius=30, fill=(100, 210, 255, 120)),
    ), blur=32)
    # Soft multi-tone screen wallpaper glow
    compose_layer(img, lambda gd: (
        gd.ellipse((cx - 135, cy - 98, cx + 35, cy + 28), fill=(56, 189, 248, 170)),
        gd.ellipse((cx - 35, cy - 84, cx + 140, cy + 40), fill=(129, 140, 248, 150)),
    ), blur=22)

    def _draw(d):
        d.rectangle((cx - 40, cy + 60, cx + 40, cy + 114), fill=(165, 174, 188, 255))
        d.rounded_rectangle((cx - 92, cy + 108, cx + 92, cy + 122), radius=7, fill=(195, 203, 214, 255))
        d.rounded_rectangle((cx - 204, cy - 140, cx + 204, cy + 68), radius=18, fill=(214, 220, 230, 255))
        d.rounded_rectangle((cx - 190, cy - 126, cx + 190, cy + 54), radius=10, fill=(15, 24, 42, 180))
        d.rounded_rectangle((cx - 118, cy + 82, cx + 118, cy + 140), radius=17, fill=(210, 216, 226, 255), outline=(245, 248, 252, 220), width=2)
        d.ellipse((cx + 78, cy + 105, cx + 90, cy + 117), fill=(48, 209, 88, 255))
    compose_layer(img, _draw)
    draw_badge(img, "MAC", (100, 210, 255), y_frac=0.675, size=22)


def draw_console(img):
    cx, cy = CW * 0.5, CH * 0.36
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 200, cy - 105, cx + 200, cy + 105), radius=48, fill=(191, 90, 242, 145)),
    ), blur=32)

    def _draw(d):
        draw_gamepad_silhouette(d, cx, cy, (38, 34, 52, 255), (191, 90, 242, 205), (191, 90, 242, 180), scale=1.65)
        # D-pad on left
        d.rounded_rectangle((cx - 106, cy - 30, cx - 58, cy - 10), radius=5, fill=(235, 232, 248, 240))
        d.rounded_rectangle((cx - 92, cy - 44, cx - 72, cy + 4), radius=5, fill=(235, 232, 248, 240))
        # 4 face buttons on right
        for dx, dy, col in ((0, -18, (244, 114, 182, 255)), (-18, 0, (192, 132, 252, 255)),
                            (18, 0, (96, 165, 250, 255)), (0, 18, (52, 211, 153, 255))):
            d.ellipse((cx + 82 + dx - 8, cy - 20 + dy - 8, cx + 82 + dx + 8, cy - 20 + dy + 8), fill=col)
        d.ellipse((cx - 12, cy - 32, cx + 12, cy - 8), fill=(191, 90, 242, 255))
    compose_layer(img, _draw)
    draw_badge(img, "GAME CONSOLE", (191, 90, 242), y_frac=0.675, size=20)


def draw_hdmi(img):
    cx, cy = CW * 0.5, CH * 0.35
    compose_layer(img, lambda gd: (
        gd.rounded_rectangle((cx - 140, cy - 105, cx + 140, cy + 95), radius=36, fill=(80, 145, 210, 115)),
    ), blur=30)

    def _draw(d):
        d.rectangle((cx - 24, cy + 68, cx + 24, cy + 142), fill=(44, 48, 58, 255))
        d.rounded_rectangle((cx - 68, cy - 44, cx + 68, cy + 74), radius=18, fill=(38, 42, 52, 255), outline=(128, 140, 162, 175), width=3)
        d.polygon([
            (cx - 52, cy - 112),
            (cx + 52, cy - 112),
            (cx + 42, cy - 44),
            (cx - 42, cy - 44),
        ], fill=(226, 180, 74, 255), outline=(248, 216, 126, 245))
        d.rectangle((cx - 30, cy - 90, cx + 30, cy - 72), fill=(44, 34, 14, 230))
    compose_layer(img, _draw)
    draw_badge(img, "HDMI", (120, 165, 225), y_frac=0.675, size=22)


CARDS = [
    ("ps5", (0, 112, 209), (0, 168, 255), draw_ps5),
    ("switch2", (255, 75, 62), (0, 200, 255), draw_switch2),
    ("switch1", (0, 178, 240), (245, 52, 60), draw_switch1),
    ("xbox", (16, 145, 36), (46, 204, 64), draw_xbox),
    ("pc", (0, 120, 212), (56, 189, 248), draw_pc),
    ("steam_deck", (26, 159, 255), (14, 100, 190), draw_steam_deck),
    ("apple_tv", (155, 160, 172), (105, 110, 122), draw_apple_tv),
    ("streaming", (94, 92, 230), (140, 120, 255), draw_streaming),
    ("soundbar", (255, 159, 10), (245, 110, 15), draw_soundbar),
    ("cable", (48, 176, 199), (34, 211, 238), draw_cable),
    ("mac", (100, 210, 255), (165, 190, 225), draw_mac),
    ("console", (191, 90, 242), (130, 80, 245), draw_console),
    ("hdmi", (90, 140, 200), (70, 95, 130), draw_hdmi),
]


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    for name, accent, secondary, fn in CARDS:
        canvas = studio_backdrop(accent, secondary)
        fn(canvas)
        out = canvas.convert("RGB").resize((W, H), Image.LANCZOS)
        path = os.path.join(OUT_DIR, name + ".png")
        out.save(path, "PNG", optimize=True)
    print(f"Generated {len(CARDS)} HDMI artwork PNGs in {OUT_DIR}")


if __name__ == "__main__":
    main()
