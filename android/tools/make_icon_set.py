"""把文生图产出的线稿切成一套 Android 图标。

管线：
  1. 只取线稿的墨色当 alpha，丢掉整张白底
  2. 裁切收紧到头部
  3. 每个目标尺寸单独合成，并按尺寸轻微膨胀线条（光学校正），
     而不是把 1024 大图硬缩——细线在小尺寸才不会断

运行：python bkw/tools/make_icon_set.py <源图>
"""

import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.join(HERE, "..", "icon")

BLUE = (26, 156, 192)
INK = (20, 24, 28)
WHITE = (250, 251, 251)

CROP = (720, 470, 1480, 1230)   # 以头部为中心，源图 2048 坐标系

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def load_ink(path, crop=CROP):
    img = Image.open(path).convert("RGB").crop(crop)
    ink = img.convert("L").point(lambda v: 255 - v)
    return ink.filter(ImageFilter.MaxFilter(3))


def alpha_at(ink, size, boost):
    a = ink.resize((size, size), Image.LANCZOS)
    if boost:
        a = a.point(lambda v: min(255, int(v * 1.35)))
        a = a.filter(ImageFilter.MaxFilter(3))
    return a


def compose_at(ink, style, size, boost=True):
    """按目标尺寸直接合成，避免先大后小的细节损失。"""
    if style == "paper":
        canvas = Image.new("RGBA", (size, size), WHITE + (255,))
        return Image.composite(Image.new("RGBA", (size, size), INK + (255,)), canvas, alpha_at(ink, size, boost))

    if style == "invert":
        canvas = Image.new("RGBA", (size, size), BLUE + (255,))
        return Image.composite(Image.new("RGBA", (size, size), WHITE + (255,)), canvas, alpha_at(ink, size, boost))

    if style == "card":
        return compose_card(ink, size, boost, BLUE)

    if style == "card_alpha":
        return compose_card(ink, size, boost, None)

    raise ValueError(style)


def compose_card(ink, size, boost, surround):
    """白色圆角卡 + 黑色线稿；surround 为 None 时卡外透明。"""
    pad = max(1, round(size * 0.035))
    inner = size - pad * 2
    canvas = Image.new("RGBA", (size, size), (surround + (255,)) if surround else (0, 0, 0, 0))

    art = Image.new("RGBA", (inner, inner), WHITE + (255,))
    art = Image.composite(
        Image.new("RGBA", (inner, inner), INK + (255,)), art, alpha_at(ink, inner, boost)
    )

    mask = Image.new("L", (inner, inner), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, inner - 1, inner - 1], radius=int(inner * 0.24), fill=255
    )
    canvas.paste(art, (pad, pad), mask)
    return canvas


def export_android(ink, out_dir, res_dir=None):
    """导出到 bkw/icon/android，并可选直接写入 app 的 res/mipmap-*。"""
    os.makedirs(out_dir, exist_ok=True)

    for name, px in DENSITIES.items():
        legacy = compose_at(ink, "card", px)
        fg_px = round(px * 108 / 48)

        # 自适应前景：白卡线稿，卡外透明，由启动器遮罩裁形
        fg = compose_at(ink, "card_alpha", round(fg_px * 0.78))

        for root in filter(None, (out_dir, res_dir)):
            d = os.path.join(root, "mipmap-" + name)
            os.makedirs(d, exist_ok=True)

            if root == out_dir:
                legacy.save(os.path.join(d, "ic_launcher.png"))

            canvas = Image.new("RGBA", (fg_px, fg_px), (0, 0, 0, 0))
            canvas.paste(fg, ((fg_px - fg.width) // 2, (fg_px - fg.height) // 2), fg)
            canvas.save(os.path.join(d, "ic_launcher_foreground.png"))

    compose_at(ink, "card", 512).save(os.path.join(out_dir, "play_store_512.png"))


def sheet(picks):
    tile, gap, pad, label_h = 260, 36, 40, 52
    w = pad * 2 + tile * len(picks) + gap * (len(picks) - 1)
    h = pad * 2 + tile + label_h + 78

    s = Image.new("RGB", (w, h), (21, 24, 28))
    d = ImageDraw.Draw(s)
    try:
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 23)
        small = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 18)
    except OSError:
        font = small = ImageFont.load_default()

    mask = Image.new("L", (tile, tile), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, tile - 1, tile - 1], radius=58, fill=255)

    for i, (icon, label) in enumerate(picks):
        x = pad + i * (tile + gap)
        art = icon.resize((tile, tile), Image.LANCZOS)
        s.paste(art, (x, pad), mask)

        tw = d.textlength(label, font=font)
        d.text((x + (tile - tw) / 2, pad + tile + 10), label, font=font, fill=(205, 211, 217))

        for j, px in enumerate((64, 48, 32)):
            mini = icon.resize((px, px), Image.LANCZOS)
            mm = Image.new("L", (px, px), 0)
            ImageDraw.Draw(mm).rounded_rectangle([0, 0, px - 1, px - 1], radius=max(4, px // 5), fill=255)
            s.paste(mini, (x + 8 + j * (px + 8), pad + tile + label_h), mm)

    d.text((pad, h - 32), "底部为 64 / 48 / 32 px 实际显示效果", font=small, fill=(126, 134, 142))

    out = os.path.join(BASE, "preview_from_t2i.png")
    s.save(out)
    return out


if __name__ == "__main__":
    src = sys.argv[1] if len(sys.argv) > 1 else ""
    if not src or not os.path.exists(src):
        raise SystemExit("请传入源图路径")

    ink = load_ink(src)
    os.makedirs(BASE, exist_ok=True)

    styles = [("paper", "A  白底线稿"), ("card", "B  蓝底白卡")]
    for style, _ in styles:
        compose_at(ink, style, 1024, boost=False).save(
            os.path.join(BASE, "icon_from_t2i_%s_1024.png" % style)
        )

    export_android(ink, os.path.join(BASE, "android"), os.path.join(HERE, "..", "app", "src", "main", "res"))

    print(sheet([(compose_at(ink, st, 1024), lb) for st, lb in styles]))
