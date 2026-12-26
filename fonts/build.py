"""Builds app/src/main/assets/fonts.bin, the shapes the app compares a screenshot with to find its font.

    pip install pillow numpy
    npm pack google-font-metadata && tar xzf google-font-metadata-*.tgz   # gives package/data/api-response.json
    python3 fonts/build.py package/data/api-response.json

Every Google Fonts family with Latin letters is included, except handwriting, in the light, regular and bold weights
it has. DSEG (seven-segment digits) is in this folder. The index holds shapes only: the app downloads the one font it needs.

Format, gzipped: number of fonts (2 bytes), then for each its name (1 byte length, UTF-8, "Family@weight" or a file in
this folder), 1 byte that says if letters follow, and per character: width / height * 100 (1 byte) and the ink in a tight
grid, 4 bits a cell. Digits use 12 x 16 cells, capitals 8 x 12.
"""
import glob, gzip, json, os, re, struct, sys, time, urllib.error, urllib.parse, urllib.request
from concurrent.futures import ProcessPoolExecutor, ThreadPoolExecutor
import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "../app/src/main/assets/fonts.bin")
CACHE = os.environ.get("FONT_CACHE", os.path.join(HERE, "cache"))
DIGITS, LETTERS = "0123456789", "ABCDEFGHIJKLMNOPQRSTUVWXYZ"


def fetch(url):
    for wait in (2, 4, 8):
        try:
            return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "AmazWatch"}), timeout=30).read()
        except urllib.error.HTTPError as e:
            if e.code in (400, 404): return None
        except OSError: pass
        time.sleep(wait)


def download(family):
    name, variants = family["family"], family["variants"]
    weights = [w for w in ("300", "400", "700") if ("regular" if w == "400" else w) in variants] or [v for v in variants if v.isdigit()][:1]
    if all(os.path.exists(f"{CACHE}/{name}@{w}.ttf") for w in weights): return
    css = fetch(f"https://fonts.googleapis.com/css2?family={urllib.parse.quote_plus(name)}:wght@{';'.join(weights)}&text={DIGITS}{LETTERS}")
    for weight, url in re.findall(r"font-weight: (\d+);\s+src: url\(([^)]+)\) format\('truetype'\)", (css or b"").decode()):
        data = fetch(url)
        if data: open(f"{CACHE}/{name}@{weight}.ttf", "wb").write(data)


def shape(font, char, width, height):
    image = Image.new("L", (400, 300))
    ImageDraw.Draw(image).text((100, 60), char, font=font, fill=255)
    ink = np.asarray(image)
    rows, columns = np.where(ink.max(1) > 127)[0], np.where(ink.max(0) > 127)[0]
    if len(rows) < 2 or len(columns) < 1: return None
    ink = ink[rows[0]:rows[-1] + 1, columns[0]:columns[-1] + 1]
    cells = (np.asarray(Image.fromarray(ink).resize((width, height), Image.BOX)).astype(int) * 15 + 127) // 255
    flat = cells.flatten()
    return bytes([min(255, max(1, round(ink.shape[1] / ink.shape[0] * 100)))]) + bytes((flat[0::2] << 4 | flat[1::2]).astype("uint8"))


def entry(path):
    try:
        own = path.startswith(HERE + os.sep) and os.path.dirname(path) == HERE
        name = os.path.basename(path)[:-4]
        top, bottom = ImageFont.truetype(path, 90).getbbox("0")[1::2]
        font = ImageFont.truetype(path, max(20, 90 * 64 // max(1, bottom - top)))
        digits = [shape(font, c, 12, 16) for c in DIGITS]
        letters = [] if own else [shape(font, c, 8, 12) for c in LETTERS]
        if None in digits or len(set(digits)) < 9: return None  # no real digits
        if None in letters: letters = []
        label = name.encode()
        return bytes([len(label)]) + label + bytes([1 if letters else 0]) + b"".join(digits + letters)
    except OSError:
        return None


if __name__ == "__main__":
    os.makedirs(CACHE, exist_ok=True)
    families = [f for f in json.load(open(sys.argv[1])) if f["category"] != "handwriting" and "latin" in f["subsets"]]
    with ThreadPoolExecutor(8) as pool: list(pool.map(download, families))
    with ProcessPoolExecutor() as pool:
        entries = [e for e in pool.map(entry, sorted(glob.glob(f"{CACHE}/*.ttf")) + sorted(glob.glob(f"{HERE}/*.ttf")), chunksize=20) if e]
    with gzip.GzipFile(OUT, "wb", mtime=0) as out: out.write(struct.pack(">H", len(entries)) + b"".join(entries))
    print(len(entries), "fonts,", os.path.getsize(OUT), "bytes")
