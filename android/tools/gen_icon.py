"""生成 BKW 应用图标（三个方向）与对比预览图。

设计取材于照片的图形语言，而非面部：
  - 青蓝底色
  - 严格的左右对称
  - 中分发线
  - 白 / 深蓝 的立领

运行：python bkw/tools/gen_icon.py
"""

import os

from PIL import Image, ImageChops, ImageDraw, ImageFont

S = 2048                # 超采样画布
OUT = 1024              # 输出尺寸
C = S // 2              # 画布中心

BG = (16, 18, 21, 255)          # 深灰底（预览用）
BLUE = (26, 156, 192, 255)      # 照片背景的青蓝
BLUE_DEEP = (17, 116, 145, 255)  # 青蓝的暗部
WHITE = (245, 247, 246, 255)    # 白领的白
HAIR = (36, 27, 24, 255)        # 头发的近黑

OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "icon")


def canvas(fill=BLUE):
    return Image.new("RGBA", (S, S), fill)


def finish(img, name):
    os.makedirs(OUT_DIR, exist_ok=True)
    path = os.path.join(OUT_DIR, name)
    img.convert("RGBA").resize((OUT, OUT), Image.LANCZOS).save(path)
    return path


# ---------------------------------------------------------------- A 窗 · 分缝
def icon_a():
    """青蓝底上的一扇白窗，窗顶一道中分线——是屏幕，也是她的发线。"""
    img = canvas()
    d = ImageDraw.Draw(img)

    box = [C - 620, C - 620, C + 620, C + 620]
    d.rounded_rectangle(box, radius=250, outline=WHITE, width=64)

    # 中分发线：从窗顶垂直落入窗内
    d.rounded_rectangle([C - 34, C - 620, C + 34, C - 120], radius=34, fill=WHITE)

    # 发丝：从发线向两侧分开的两道斜线
    for sign in (-1, 1):
        d.line(
            [(C + sign * 30, C - 560), (C + sign * 210, C - 400)],
            fill=WHITE,
            width=52,
            joint="curve",
        )
        # 圆头收尾
        d.ellipse(
            [C + sign * 210 - 26, C - 400 - 26, C + sign * 210 + 26, C - 400 + 26],
            fill=WHITE,
        )

    return finish(img, "icon_a_window_1024.png")


# ---------------------------------------------------------------- B 双襟
def icon_b():
    """两道白斜杠合成一个开口——既是她的立领，也是被推开一半的门。"""
    img = canvas()
    d = ImageDraw.Draw(img)

    for sign in (-1, 1):
        d.line(
            [(C + sign * 430, C - 350), (C + sign * 70, C + 350)],
            fill=WHITE,
            width=150,
            joint="curve",
        )
        for x, y in ((C + sign * 430, C - 350), (C + sign * 70, C + 350)):
            d.ellipse([x - 75, y - 75, x + 75, y + 75], fill=WHITE)

    return finish(img, "icon_b_collar_1024.png")


# ---------------------------------------------------------------- C 剪影
def icon_c():
    """一个没有五官的剪影：白圆、深发、一道青蓝的中分线。"""
    img = canvas()
    head_box = [C - 430, C - 470, C + 430, C + 390]

    # 头部白圆
    d = ImageDraw.Draw(img)
    d.ellipse(head_box, fill=WHITE)

    # 头发层：深色椭圆覆盖上半部，再用头部圆做遮罩
    hair = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    hd = ImageDraw.Draw(hair)
    hd.ellipse([C - 430, C - 500, C + 430, C + 40], fill=HAIR)
    # 中分线：用底色在头发上划出一道
    hd.rounded_rectangle([C - 16, C - 520, C + 16, C + 60], radius=16, fill=BLUE)
    hd.rounded_rectangle([C - 16, C - 520, C + 16, C + 60], radius=16, fill=BLUE)

    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).ellipse(head_box, fill=255)
    hair.putalpha(ImageChops.multiply(hair.getchannel("A"), mask))

    img.alpha_composite(hair)
    return finish(img, "icon_c_silhouette_1024.png")


# ---------------------------------------------------------------- 预览拼图
def preview(paths):
    tile, gap, padX, padY, label_h = 360, 48, 48, 48, 64
    w = padX * 2 + tile * len(paths) + gap * (len(paths) - 1)
    h = padY * 2 + tile + label_h

    sheet = Image.new("RGB", (w, h), (21, 24, 28))

    try:
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 30)
    except OSError:
        font = ImageFont.load_default()

    labels = ["A  窗 · 分缝", "B  双襟", "C  剪影"]
    draw = ImageDraw.Draw(sheet)

    for i, p in enumerate(paths):
        x = padX + i * (tile + gap)
        icon = Image.open(p).convert("RGBA").resize((tile, tile), Image.LANCZOS)

        mask = Image.new("L", (tile, tile), 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, tile - 1, tile - 1], radius=84, fill=255)

        sheet.paste(icon, (x, padY), mask)

        text = labels[i] if i < len(labels) else os.path.basename(p)
        tw = draw.textlength(text, font=font)
        draw.text((x + (tile - tw) / 2, padY + tile + 16), text, font=font, fill=(200, 206, 212))

    out = os.path.join(OUT_DIR, "preview_3up.png")
    sheet.save(out)
    return out


if __name__ == "__main__":
    paths = [icon_a(), icon_b(), icon_c()]
    sheet = preview(paths)
    for p in paths + [sheet]:
        print(p)
