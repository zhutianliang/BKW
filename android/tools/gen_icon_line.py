"""BKW 图标 · 简笔画版本（第三版）。

结构：半身像。圆脸 + 中分发际线 + 肩线，小尺寸才认得出来是一张脸。

运行：python bkw/tools/gen_icon_line.py
"""

import os

from PIL import Image, ImageDraw, ImageFont

S = 3072
OUT = 1024
C = S // 2

BLUE = (26, 156, 192, 255)
WHITE = (247, 249, 248, 255)
SHEET_BG = (21, 24, 28)

W_MAIN = 170
W_HAIR = 156
W_FACE = 122

HEAD_CY = C - 170
RX, RY = 370, 410

OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "icon")


def stroke(d, pts, w, color=WHITE):
    d.line(pts, fill=color, width=int(w), joint="curve")
    for x, y in (pts[0], pts[-1]):
        d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=color)


def bez(p0, p1, p2, p3, n=90):
    pts = []
    for i in range(n + 1):
        t = i / n
        m = 1 - t
        x = m**3 * p0[0] + 3 * m * m * t * p1[0] + 3 * m * t * t * p2[0] + t**3 * p3[0]
        y = m**3 * p0[1] + 3 * m * m * t * p1[1] + 3 * m * t * t * p2[1] + t**3 * p3[1]
        pts.append((x, y))
    return pts


def draw_figure(d, expression="calm"):
    top = HEAD_CY - RY

    # 肩：一整条平缓的弧，中间高两侧低
    shoulder = bez((C - 640, C + 640), (C - 280, C + 350), (C + 280, C + 350), (C + 640, C + 640))
    stroke(d, shoulder, W_MAIN)

    # 脸
    d.ellipse([C - RX, HEAD_CY - RY, C + RX, HEAD_CY + RY], outline=WHITE, width=W_MAIN)

    # 发际线：压到眉上，留出真正的头发厚度
    hairline = bez((C - 370, C - 60), (C - 320, C - 520), (C + 320, C - 520), (C + 370, C - 60))
    stroke(d, hairline, W_HAIR)

    # 中分发线
    stroke(d, [(C, top + 12), (C, top + 200)], W_HAIR)

    eye_y = HEAD_CY - 10
    eye_dx = 150

    def open_eye(cx):
        stroke(d, [(cx - 46, eye_y), (cx + 46, eye_y)], W_FACE)

    def closed_eye(cx):
        d.arc([cx - 62, eye_y - 92, cx + 62, eye_y + 12], start=200, end=340, fill=WHITE, width=W_FACE)

    if expression == "smile":
        closed_eye(C - eye_dx)
        closed_eye(C + eye_dx)
    elif expression == "wink":
        closed_eye(C - eye_dx)
        open_eye(C + eye_dx)
    else:
        open_eye(C - eye_dx)
        open_eye(C + eye_dx)

    if expression in ("smile", "wink"):
        d.arc([C - 100, HEAD_CY + 150, C + 100, HEAD_CY + 290], start=20, end=160, fill=WHITE, width=W_FACE)
    else:
        stroke(d, [(C - 56, HEAD_CY + 216), (C + 56, HEAD_CY + 216)], W_FACE)


def render(expression="calm", tilt=0.0, name="icon.png"):
    img = Image.new("RGBA", (S, S), BLUE)
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    draw_figure(ImageDraw.Draw(layer), expression)

    if tilt:
        layer = layer.rotate(tilt, resample=Image.BICUBIC, center=(C, C - 60))

    img.alpha_composite(layer)

    os.makedirs(OUT_DIR, exist_ok=True)
    path = os.path.join(OUT_DIR, name)
    img.convert("RGB").resize((OUT, OUT), Image.LANCZOS).save(path)
    return path


VARIANTS = [
    ("calm", 0, "icon_line_calm_1024.png", "A  平静"),
    ("smile", 0, "icon_line_smile_1024.png", "B  微笑"),
    ("calm", 11, "icon_line_tilt_1024.png", "C  歪头"),
    ("wink", 0, "icon_line_wink_1024.png", "D  眨眼"),
]


def preview(paths):
    tile, gap, pad, label_h, strip_h = 292, 40, 44, 58, 92
    w = pad * 2 + tile * len(paths) + gap * (len(paths) - 1)
    h = pad * 2 + tile + label_h + strip_h

    sheet = Image.new("RGB", (w, h), SHEET_BG)
    draw = ImageDraw.Draw(sheet)

    try:
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 26)
        font_s = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 20)
    except OSError:
        font = font_s = ImageFont.load_default()

    mask = Image.new("L", (tile, tile), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, tile - 1, tile - 1], radius=70, fill=255)

    for i, (path, label) in enumerate(paths):
        x = pad + i * (tile + gap)
        icon = Image.open(path).convert("RGBA").resize((tile, tile), Image.LANCZOS)
        sheet.paste(icon, (x, pad), mask)

        tw = draw.textlength(label, font=font)
        draw.text((x + (tile - tw) / 2, pad + tile + 14), label, font=font, fill=(205, 211, 217))

        for j, small in enumerate((64, 48, 32)):
            mini = icon.resize((small, small), Image.LANCZOS)
            mini_mask = Image.new("L", (small, small), 0)
            ImageDraw.Draw(mini_mask).rounded_rectangle(
                [0, 0, small - 1, small - 1], radius=max(4, small // 5), fill=255
            )
            sheet.paste(mini, (x + 12 + j * (small + 12), pad + tile + label_h + 4), mini_mask)

    draw.text((pad, h - 36), "底部为 64 / 48 / 32 px 实际显示效果", font=font_s, fill=(126, 134, 142))

    out = os.path.join(OUT_DIR, "preview_line_4up.png")
    sheet.save(out)
    return out


if __name__ == "__main__":
    made = []
    for expression, tilt, name, label in VARIANTS:
        made.append((render(expression, tilt, name), label))
    print(preview(made))
