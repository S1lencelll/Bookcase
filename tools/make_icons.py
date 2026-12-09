from PIL import Image, ImageDraw
import os

SRC = r"C:\Users\Administrator\.dsh\attachments\v1\objects\14\140a863d93d0e61c90d5979e2918343c2b2b794f570c8e4d49fb5597b471a9e3"
RES = r"F:\Art\Reader\app\src\main\res"

img = Image.open(SRC).convert("RGBA")
print("source:", img.size)

DENSITIES = {
    "mdpi": 1.0,
    "hdpi": 1.5,
    "xhdpi": 2.0,
    "xxhdpi": 3.0,
    "xxxhdpi": 4.0,
}

def ensure(path):
    os.makedirs(path, exist_ok=True)

def square_icon(size):
    """方形 legacy 图标：原图缩放（原图自带深色底与圆形构图）"""
    return img.resize((size, size), Image.LANCZOS)

def round_icon(size):
    """圆形 legacy 图标：圆形遮罩 + 抗锯齿"""
    big = img.resize((size * 4, size * 4), Image.LANCZOS)
    mask = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, size * 4 - 1, size * 4 - 1), fill=255)
    out = Image.new("RGBA", (size * 4, size * 4), (0, 0, 0, 0))
    out.paste(big, (0, 0), mask)
    return out.resize((size, size), Image.LANCZOS)

# 1) legacy 图标（API 26 以下 / 部分启动器的 fallback）
for name, scale in DENSITIES.items():
    d = os.path.join(RES, f"mipmap-{name}")
    ensure(d)
    px = int(48 * scale)
    square_icon(px).save(os.path.join(d, "ic_launcher.png"))
    round_icon(px).save(os.path.join(d, "ic_launcher_round.png"))
    print("legacy", name, px)

# 2) adaptive icon 前景：108dp 画布，主体缩到 92% 居中，留出安全边
for name, scale in DENSITIES.items():
    d = os.path.join(RES, f"mipmap-{name}")
    canvas_px = int(108 * scale)
    inner = int(canvas_px * 0.92)
    fg = Image.new("RGBA", (canvas_px, canvas_px), (0, 0, 0, 0))
    scaled = img.resize((inner, inner), Image.LANCZOS)
    offset = (canvas_px - inner) // 2
    fg.paste(scaled, (offset, offset))
    fg.save(os.path.join(d, "ic_launcher_foreground.png"))
    print("foreground", name, canvas_px)

# 3) 预览图（512，圆角方形），用于交付展示
preview_dir = r"F:\Art\Reader\preview"
ensure(preview_dir)
size = 512
preview = img.resize((size, size), Image.LANCZOS)
mask = Image.new("L", (size * 4, size * 4), 0)
ImageDraw.Draw(mask).rounded_rectangle(
    (0, 0, size * 4 - 1, size * 4 - 1), radius=int(size * 4 * 0.22), fill=255
)
out = Image.new("RGBA", (size * 4, size * 4), (0, 0, 0, 0))
out.paste(img.resize((size * 4, size * 4), Image.LANCZOS), (0, 0), mask)
out.resize((size, size), Image.LANCZOS).save(os.path.join(preview_dir, "icon-preview-512.png"))
print("preview saved")

# 4) 取一个主色调，用作 adaptive icon 背景
small = img.resize((32, 32), Image.LANCZOS).convert("RGB")
px = small.getpixel((16, 26))  # 偏下位置，接近背景紫
print("bg color sample:", px)

