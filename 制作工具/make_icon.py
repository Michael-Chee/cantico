"""把用户提供的插画生成 Android 启动图标资源。
输入一张正方形图；输出：
- mipmap-anydpi-v26/ic_launcher.xml + ic_launcher_background.xml（自适应图标）
- 各密度 ic_launcher_foreground.png（108dp 画布，主图居中放大到安全区）
- 各密度 ic_launcher.png（legacy，圆角方形）
"""
import sys, os
from PIL import Image, ImageDraw

src_path, res_dir = sys.argv[1], sys.argv[2]
im = Image.open(src_path).convert("RGBA")
BG = (6, 70, 34, 255)  # 深绿，取自图片背景

# 各密度：倍数 -> 108dp 前景像素尺寸 / 48dp legacy 像素尺寸
DENSITIES = {
    "mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0,
}

def rounded_mask(size, radius_ratio):
    mask = Image.new("L", size, 0)
    d = ImageDraw.Draw(mask)
    r = int(size[0] * radius_ratio)
    d.rounded_rectangle([0, 0, size[0] - 1, size[1] - 1], radius=r, fill=255)
    return mask

for name, mult in DENSITIES.items():
    ddir = os.path.join(res_dir, "mipmap-" + name)
    os.makedirs(ddir, exist_ok=True)

    # --- 自适应前景：108dp 透明画布，主图铺满并略微放大让主体突出 ---
    fg_size = int(round(108 * mult))
    fg = Image.new("RGBA", (fg_size, fg_size), (0, 0, 0, 0))
    # 主图放大到 108dp 画布的 100%，中心对齐（插画本体已是圆形构图，直接铺满）
    art = im.resize((fg_size, fg_size), Image.LANCZOS)
    fg.paste(art, (0, 0))
    fg.save(os.path.join(ddir, "ic_launcher_foreground.png"))

    # --- legacy 图标：48dp，主图铺满 + 圆角方形裁切 ---
    lg_size = int(round(48 * mult))
    legacy = im.resize((lg_size, lg_size), Image.LANCZOS).convert("RGBA")
    # 圆角遮罩（Android 传统图标约 1/6 圆角）
    mask = rounded_mask((lg_size, lg_size), 1 / 6)
    out = Image.new("RGBA", (lg_size, lg_size), BG)
    out.paste(legacy, (0, 0), mask)
    out.convert("RGB").save(os.path.join(ddir, "ic_launcher.png"))
    # round 图标：圆形遮罩
    rmask = Image.new("L", (lg_size, lg_size), 0)
    ImageDraw.Draw(rmask).ellipse([0, 0, lg_size - 1, lg_size - 1], fill=255)
    out2 = Image.new("RGBA", (lg_size, lg_size), BG)
    out2.paste(legacy, (0, 0), rmask)
    out2.convert("RGB").save(os.path.join(ddir, "ic_launcher_round.png"))

# --- 自适应图标定义（API 26+）---
v26 = os.path.join(res_dir, "mipmap-anydpi-v26")
os.makedirs(v26, exist_ok=True)
launcher_xml = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background"/>
    <foreground android:drawable="@mipmap/ic_launcher_foreground"/>
</adaptive-icon>
'''
with open(os.path.join(v26, "ic_launcher.xml"), "w", encoding="utf-8") as f:
    f.write(launcher_xml)
with open(os.path.join(v26, "ic_launcher_round.xml"), "w", encoding="utf-8") as f:
    f.write(launcher_xml)

bg_xml = '''<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="ic_launcher_background">#064622</color>
</resources>
'''
with open(os.path.join(res_dir, "values", "ic_launcher_background.xml"), "w", encoding="utf-8") as f:
    f.write(bg_xml)

print("done. generated icon resources under", res_dir)
for n in DENSITIES:
    d = os.path.join(res_dir, "mipmap-" + n)
    print(" ", n, sorted(os.listdir(d)))
