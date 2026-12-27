"""Makes the fonts that come with the app, in app/src/main/assets/appfonts and watchfonts, from the Google Fonts repository.

    pip install fonttools
    python3 fonts/bundle.py

They keep only the characters that are needed: Latin letters for the app, and capitals, digits and signs for watch faces,
where the names say the weight, as in fonts.bin. The app sets the weight of the whole ones itself. The licenses go to fonts/licenses.
"""
import io, os, urllib.parse, urllib.request
from concurrent.futures import ProcessPoolExecutor
from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "../app/src/main/assets")
REPO = "https://raw.githubusercontent.com/google/fonts/main/"
LATIN = [*range(0x20, 0x7F), *range(0xA0, 0x180), 0x218, 0x219, 0x21A, 0x21B, *range(0x2010, 0x2023), 0x2026, 0x2030, 0x2039, 0x203A, 0x20AC, 0x2122, 0x2190, 0x2191, 0x2192, 0x2193, 0x2212, 0xD7, 0xF7]
FACE = [*range(0x20, 0x7F), 0xB0, 0xB7]

APP = {
    "Inter": "ofl/inter/Inter[opsz,wght].ttf", "Open Sans": "ofl/opensans/OpenSans[wdth,wght].ttf",
    "Atkinson Hyperlegible": "ofl/atkinsonhyperlegiblenext/AtkinsonHyperlegibleNext[wght].ttf", "Lexend": "ofl/lexend/Lexend[wght].ttf",
    "Nunito": "ofl/nunito/Nunito[wght].ttf", "Montserrat": "ofl/montserrat/Montserrat[wght].ttf", "Rubik": "ofl/rubik/Rubik[wght].ttf",
    "Oswald": "ofl/oswald/Oswald[wght].ttf", "Orbitron": "ofl/orbitron/Orbitron[wght].ttf",
    "Lora": "ofl/lora/Lora[wght].ttf", "JetBrains Mono": "ofl/jetbrainsmono/JetBrainsMono[wght].ttf",
}
WATCH = {
    "Orbitron@700": "ofl/orbitron/Orbitron[wght].ttf", "Oswald@700": "ofl/oswald/Oswald[wght].ttf", "Bebas Neue@400": "ofl/bebasneue/BebasNeue-Regular.ttf",
    "Rajdhani@700": "ofl/rajdhani/Rajdhani-Bold.ttf", "Teko@700": "ofl/teko/Teko[wght].ttf", "Chakra Petch@700": "ofl/chakrapetch/ChakraPetch-Bold.ttf",
    "Exo 2@700": "ofl/exo2/Exo2[wght].ttf", "Quantico@700": "ofl/quantico/Quantico-Bold.ttf", "Audiowide@400": "ofl/audiowide/Audiowide-Regular.ttf",
    "Michroma@400": "ofl/michroma/Michroma-Regular.ttf", "Russo One@400": "ofl/russoone/RussoOne-Regular.ttf", "Anton@400": "ofl/anton/Anton-Regular.ttf",
    "Montserrat@300": "ofl/montserrat/Montserrat[wght].ttf", "Poiret One@400": "ofl/poiretone/PoiretOne-Regular.ttf",
    "Bodoni Moda@700": "ofl/bodonimoda/BodoniModa[opsz,wght].ttf", "Righteous@400": "ofl/righteous/Righteous-Regular.ttf",
    "Share Tech Mono@400": "ofl/sharetechmono/ShareTechMono-Regular.ttf", "VT323@400": "ofl/vt323/VT323-Regular.ttf",
    "Press Start 2P@400": "ofl/pressstart2p/PressStart2P-Regular.ttf",
}
# Their makers keep the name for the font as they made it, so these come whole.
RESERVED = {"Orbitron", "Lora", "Audiowide", "Quantico", "Righteous", "Russo One", "Share Tech Mono", "Press Start 2P"}


def fetch(path): return urllib.request.urlopen(REPO + urllib.parse.quote(path), timeout=60).read()


def make(job):
    folder, name, path = job
    whole, license = fetch(path), fetch(os.path.dirname(path) + "/OFL.txt")
    os.makedirs(f"{ASSETS}/{folder}", exist_ok=True); os.makedirs(f"{HERE}/licenses", exist_ok=True)
    open(f"{HERE}/licenses/{path.split('/')[1]}.txt", "wb").write(license)
    target = f"{ASSETS}/{folder}/{name}.ttf"
    if name.split("@")[0] in RESERVED:
        open(target, "wb").write(whole)
        return f"{folder}/{name}: {len(whole)} whole"
    font = TTFont(io.BytesIO(whole))
    if "fvar" in font:
        axes = {axis.axisTag: None for axis in font["fvar"].axes}  # everything but the weight stays as designed
        axes["wght"] = int(name.split("@")[1]) if folder == "watchfonts" else (400, 700)
        fixed = io.BytesIO()
        instancer.instantiateVariableFont(font, axes).save(fixed)  # read again, or cutting it fails
        font = TTFont(io.BytesIO(fixed.getvalue()))
    options = subset.Options(hinting=False, name_IDs=[0, 1, 2, 3, 4, 5, 6, 13, 14], notdef_outline=True)
    options.layout_features = ["*"] if folder == "watchfonts" else ["kern", "mark", "mkmk", "ccmp", "locl"]
    cut = subset.Subsetter(options)
    cut.populate(unicodes=LATIN if folder == "appfonts" else FACE)
    cut.subset(font)
    font.save(target)
    return f"{folder}/{name}: {os.path.getsize(target)}"


if __name__ == "__main__":
    jobs = [("appfonts", *item) for item in APP.items()] + [("watchfonts", *item) for item in WATCH.items()]
    with ProcessPoolExecutor(4) as pool:
        for line in pool.map(make, jobs): print(line)
