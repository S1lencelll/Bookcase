"""Offline contact sheet generated locally from the simulator PNGs, with no remote code."""
import html
from pathlib import Path
import struct


SCREENS = {"shelf": "书架", "discover": "发现", "circle": "书圈",
           "stats": "阅历", "profile": "我的", "workshop": "主题工坊"}


def validate_image(path: Path):
    with path.open("rb") as stream:
        header = stream.read(24)
        if header[:16] != b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR" or len(header) < 24:
            raise ValueError(f"模拟器截图格式不正确 · {path.name}")
        width, height = struct.unpack(">II", header[16:24])
        if not (640 <= width < height <= 4200 and 10000 < path.stat().st_size <= 12 * 1024**2):
            raise ValueError(f"模拟器截图尺寸异常 · {path.name}")
        stream.seek(-12, 2)
        if stream.read() != b"\0\0\0\0IEND\xaeB\x60\x82":
            raise ValueError(f"模拟器截图不完整 · {path.name}")
    return width, height


def gallery(folder: Path, version, build, revision):
    """Only reference allowlisted PNGs. Never render remote HTML from a build archive."""
    cards = []
    dimensions = None
    for number, (key, title) in enumerate(SCREENS.items(), 1):
        path = folder / (key + ".png")
        size = validate_image(path)
        if dimensions and size != dimensions:
            raise ValueError("截图分辨率不一致，请检查本次构建。")
        dimensions = size
        cards.append(f'<a href="{path.name}"><span><small>0{number}</small>{title}'
                     f'<i aria-hidden="true">↗</i></span><img src="{path.name}" alt="{title}"'
                     f' width="{size[0]}" height="{size[1]}"></a>')
    info = html.escape(f"v{version}  ·  构建 {build}  ·  {revision[:8]}")
    dest = folder / "index.html"
    dest.write_text("""<!doctype html>
<html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self' file:; style-src 'unsafe-inline'; base-uri 'none'">
<title>星阅 · iPhone 界面预览</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#f3f4fb;color:#242541;font:15px/1.5 system-ui,"Microsoft YaHei",sans-serif}
header,main{width:min(1150px,94%);margin:24px auto}
header{color:white;border-radius:24px;padding:25px clamp(18px,4vw,42px);background:
radial-gradient(circle at 95% 35%,#ffd47d 0 3px,transparent 4px),
radial-gradient(circle at 91% 60%,#cab6ff 0 2px,transparent 3px),
radial-gradient(circle at 87% 23%,#fff 0 1px,transparent 2px),
linear-gradient(115deg,#302765,#544493 62%,#7d69dd)}
b{font-size:12px;letter-spacing:2px;color:#e1dafe}
h1{font-size:clamp(22px,4vw,32px);line-height:1.25;margin:.3em 0}
p{color:#ecebff;margin:.6em 0 0;font-size:14px}
main{display:grid;gap:clamp(10px,1.7vw,24px);grid-template-columns:repeat(3,1fr)}
a{color:inherit;background:white;padding:clamp(10px,1.35vw,18px);border:1px solid #e4e5f4;
border-radius:22px;text-decoration:none;box-shadow:0 5px 18px #35257508;min-width:0}
a:hover,a:focus-visible{outline:2px solid #7966d8}
span{display:flex;align-items:center;font-size:17px;font-weight:650;margin:0 4px 12px}
small,i{color:#6555b9;font-size:14px;font-weight:500;margin-right:10px}
i{margin:0 0 0 auto;font-style:normal}
img{display:block;width:100%;height:auto;border-radius:12px;box-shadow:0 0 0 1px #e8e9f0}
@media(max-width:800px){main{grid-template-columns:repeat(2,1fr)}}
@media(max-width:470px){main{grid-template-columns:1fr}}
</style><body><header><b>✦  STARREADER　 /　 IPHONE</b><h1>星阅 · iPhone 界面预览</h1>
<p>""" + info + f"　{dimensions[0]} × {dimensions[1]}" +
                    "</p><p>iPhone 模拟器实测 · 离线示例数据 · 点击查看原图</p></header><main>" +
                    "".join(cards) + "</main></body></html>\n", encoding="utf-8")
    return dest
