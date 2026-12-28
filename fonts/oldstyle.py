"""Lists the families in fonts.bin whose digits reach above or below the line, in core/src/main/resources/oldstyle.txt.

    pip install pillow
    python3 fonts/oldstyle.py

A watch face needs digits of one height, so these are never offered as a match. Run it after build.py.
"""
import gzip, io, os, re, struct, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
from PIL import ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))


def families():
    data = gzip.open(os.path.join(HERE, "../app/src/main/assets/fonts.bin")).read()
    at, out = 2, {}
    for _ in range(struct.unpack(">H", data[:2])[0]):
        name = data[at + 1:at + 1 + data[at]].decode()
        at += 1 + data[at]
        at += 1 + 10 * (1 + 12 * 16 // 2) + (26 * (1 + 8 * 12 // 2) if data[at] else 0)
        if "@" in name: out.setdefault(*name.split("@"))
    return out.items()


def uneven(item):
    family, weight = item
    css = urllib.request.urlopen(f"https://fonts.googleapis.com/css2?family={urllib.parse.quote_plus(family)}:wght@{weight}&text=0123456789", timeout=20).read().decode()
    font = ImageFont.truetype(io.BytesIO(urllib.request.urlopen(re.search(r"url\((https://[^)]+)\)", css).group(1), timeout=20).read()), 200)
    boxes = [font.getbbox(c) for c in "0123456789"]
    _, top, _, bottom = boxes[0]
    return family, max(max(abs(b[1] - top), abs(b[3] - bottom)) for b in boxes) > (bottom - top) * 0.12


if __name__ == "__main__":
    with ThreadPoolExecutor(16) as pool: names = sorted(name for name, yes in pool.map(uneven, families()) if yes)
    open(os.path.join(HERE, "../core/src/main/resources/oldstyle.txt"), "w").write("\n".join(names) + "\n")
    print(len(names), "families")
