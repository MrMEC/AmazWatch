"""Stand-ins for the kinds of faces that detection had trouble with, drawn from scratch."""
import io, math, os, subprocess
from PIL import Image, ImageDraw, ImageFont, ImageFilter
K = 2; S = 466 * K
def get(url, to):
    for _ in range(6):
        if os.path.exists(to): return to
        subprocess.run(["curl", "-fsSL", "-o", to, url])
G = "https://raw.githubusercontent.com/google/fonts/main/ofl/"
FONTS = {"barlow": G + "barlow/Barlow-SemiBold.ttf", "narrow": G + "barlowcondensed/BarlowCondensed-Bold.ttf", "wide": G + "michroma/Michroma-Regular.ttf", "sans": "https://raw.githubusercontent.com/rsms/inter/v3.19/docs/font-files/Inter-Medium.otf", "sansr": "https://raw.githubusercontent.com/rsms/inter/v3.19/docs/font-files/Inter-Medium.otf"}
class Face:
    def __init__(self, back):
        self.im = Image.new("RGB", (S, S), "black"); self.d = ImageDraw.Draw(self.im); self.d.ellipse([0, 0, S - 1, S - 1], fill=back)
    def font(self, name, h):
        path = get(FONTS[name], name + ".ttf"); f = ImageFont.truetype(path, 200); l, t, r, b = f.getbbox("0"); return ImageFont.truetype(path, 200 * h * K / (b - t))
    def text(self, s, x, base, h, color, font="barlow", anchor="ms"): self.d.text((x * K, base * K), s, font=self.font(font, h), fill=color, anchor=anchor)
    def poly(self, points, color): self.d.polygon([(x * K, y * K) for x, y in points], fill=color)
    def pill(self, x, y, w, h, color): self.d.rounded_rectangle([x * K, y * K, (x + w) * K, (y + h) * K], 10 * K, fill=color)
    def ring(self, x, y, r, w, dark, light, share):
        b = [(x - r) * K, (y - r) * K, (x + r) * K, (y + r) * K]; self.d.arc(b, 0, 360, fill=dark, width=w * K); self.d.arc(b, -90, -90 + 360 * share, fill=light, width=w * K)
    def icon(self, name, x, y, h, color):
        import cairosvg
        get("https://raw.githubusercontent.com/Templarian/MaterialDesign-SVG/master/svg/" + name + ".svg", name + ".svg")
        mark = Image.open(io.BytesIO(cairosvg.svg2png(url=name + ".svg", output_width=400, output_height=400))).convert("RGBA").getchannel("A")
        mark = mark.crop(mark.getbbox()); mark = mark.resize((round(mark.width * h * K / mark.height), h * K), Image.LANCZOS)
        self.im.paste(Image.new("RGB", mark.size, color), (round(x * K - mark.width / 2), round((y - h / 2) * K)), mark)
    def round(self, s, r, middle, h, color, inward=False, font="barlow"):
        """Text along a circle, its middle at so many degrees from the top."""
        f = self.font(font, h); at = -f.getlength(s) / 2
        for c in s:
            w = f.getlength(c); turn = middle + (-1 if inward else 1) * math.degrees((at + w / 2) / (r * K)); at += w
            tile = Image.new("L", (200, 200)); ImageDraw.Draw(tile).text((100, 100 + h * K / 2), c, font=f, fill=255, anchor="ms")
            tile = tile.rotate(-(turn + (180 if inward else 0)), Image.BICUBIC); a = math.radians(turn)
            self.im.paste(color, (round(S / 2 + r * K * math.sin(a)) - 100, round(S / 2 - r * K * math.cos(a)) - 100), tile)
    def bar(self, r, w, start, sweep, color, stripes=0):
        if stripes:
            for i in range(stripes):
                a = math.radians(start + sweep * (i + .5) / stripes); self.d.line([S / 2 + (r - w / 2) * K * math.sin(a), S / 2 - (r - w / 2) * K * math.cos(a), S / 2 + (r + w / 2) * K * math.sin(a), S / 2 - (r + w / 2) * K * math.cos(a)], fill=color, width=4 * K); 
            return
        for i in range(int(sweep * 4)):
            a = math.radians(start + i / 4); x, y = S / 2 + r * K * math.sin(a), S / 2 - r * K * math.cos(a); self.d.ellipse([x - w * K / 2, y - w * K / 2, x + w * K / 2, y + w * K / 2], fill=color)
    def save(self, path): self.im.filter(ImageFilter.GaussianBlur(0.8)).save(path)
def stack(path):
    f = Face((8, 8, 9)); white, grey = (250, 250, 250), (134, 141, 155)
    f.text("09", 235, 222, 88, white); f.text("57", 235, 338, 88, grey)
    f.icon("fire", 176, 95, 30, grey); f.text("132", 235, 105, 19, white); f.icon("shoe-sneaker", 176, 369, 22, grey); f.text("2634", 236, 378, 19, white)
    f.pill(319, 189, 56, 38, grey); f.text("PM", 347, 216, 15, white); f.pill(319, 244, 56, 38, grey); f.text("39", 347, 271, 15, white); f.text("84\u00b0F", 346, 317, 16, white)
    f.icon("weather-cloudy", 345, 155, 34, (210, 225, 240)); f.ring(113, 157, 25, 6, (24, 92, 68), (54, 214, 150), .09); f.icon("lightning-bolt", 113, 157, 22, (54, 214, 150)); f.ring(113, 312, 25, 6, (58, 62, 70), grey, .26)
    f.text("BPM", 113, 215, 9, white); f.text("169", 114, 244, 18, white); f.icon("heart", 113, 262, 14, (240, 70, 70)); f.save(path)
def panel(path):
    f = Face((14, 22, 33)); pale, dark, hot = (217, 218, 212), (14, 22, 33), (255, 94, 3)
    f.poly([(0, 40), (466, 40), (466, 124), (0, 124)], pale); f.poly([(0, 156), (466, 156), (466, 262), (0, 262)], pale)
    f.poly([(0, 124), (155, 124), (128, 156), (0, 156)], hot); f.poly([(317, 124), (328, 124), (301, 156), (290, 156)], pale)
    f.poly([(0, 156), (38, 180), (38, 262), (0, 290)], dark); f.poly([(466, 156), (428, 180), (428, 262), (466, 290)], dark)
    f.text("SWIFT", 233, 30, 14, pale, "wide"); f.text("84\u00b0F", 150, 112, 19, "black", "wide"); f.text("86\u00b0F", 322, 112, 19, "black", "wide"); f.text("TODAY'S", 330, 64, 9, "black", "wide"); f.text("HIGH", 330, 78, 9, "black", "wide"); f.icon("weather-cloudy", 150, 68, 20, "black")
    f.text("SUN", 78, 149, 15, "black", "wide"); f.text("27", 184, 149, 15, pale, "wide"); f.text("DEC", 252, 149, 15, hot, "wide"); f.text("SEC.", 352, 149, 9, pale, "wide"); f.text("29", 405, 149, 15, hot, "wide")
    f.text("09:55", 233, 234, 56, "black", "wide"); f.text("STEPS", 143, 282, 9, pale, "wide"); f.text("2630", 143, 318, 20, pale, "wide"); f.text("POWER", 326, 282, 9, pale, "wide"); f.text("9%", 326, 318, 20, pale, "wide")
    f.text("HEART RATE", 233, 382, 9, pale, "wide"); f.text("168", 233, 418, 20, pale, "wide"); f.text("BPM", 233, 446, 11, hot, "wide")
    side = Image.new("L", (160, 80)); ImageDraw.Draw(side).text((80, 62), "PM", font=f.font("wide", 14), fill=255, anchor="ms"); side = side.rotate(90, expand=True); f.im.paste(pale, (round(447 * K) - 40, 220 * K - 80), side); f.save(path)
def slant(path):
    f = Face((3, 3, 3)); sky, violet = (12, 209, 253), (165, 95, 254)
    f.poly([(160, 40), (366, 40), (322, 86), (118, 86)], "white"); f.text("DEC", 218, 80, 24, "black", "narrow"); f.text("27", 290, 80, 36, "black", "narrow")
    f.poly([(362, 100), (390, 100), (412, 138), (440, 138), (440, 202), (362, 202)], sky); f.text("09", 130, 262, 156, "white", "narrow"); f.text("57", 297, 198, 88, "white", "narrow"); f.text("09", 402, 192, 40, "black", "narrow")
    f.text("72", 312, 258, 38, "white", "narrow"); f.icon("heart", 368, 240, 40, "white"); f.poly([(0, 268), (410, 268), (410, 274), (0, 274)], violet)
    f.poly([(80, 300), (336, 300), (336, 346), (120, 346)], sky); f.text("2634", 278, 342, 36, "black", "narrow"); f.icon("shoe-sneaker", 366, 322, 36, "white")
    f.poly([(66, 306), (90, 306), (140, 358), (280, 358), (280, 405), (164, 405)], violet); f.text("132", 236, 400, 36, "black", "narrow"); f.icon("fire", 296, 380, 40, "white"); f.save(path)
def dial(path):
    f = Face((6, 6, 7)); green, sky, white = (48, 209, 88), (70, 160, 190), (245, 245, 245); C = S / 2
    for i in range(60):
        a = math.radians(i * 6); r = 222 if i % 5 else 217; f.d.line([C + 230 * K * math.sin(a), C - 230 * K * math.cos(a), C + r * K * math.sin(a), C - r * K * math.cos(a)], fill=white, width=2 * K if i % 5 else 5 * K)
    f.text("12", 233, 76, 46, white, "wide"); f.text("6", 233, 438, 46, white, "wide"); f.text("9", 55, 258, 46, white, "wide"); f.text("28", 415, 243, 15, white)
    f.bar(199, 17, 293, 48, (18, 70, 34)); f.bar(199, 17, 293, 34, green); f.round("3,457", 172, -44, 13, green); f.bar(199, 17, 28, 46, sky, 20); f.round("85%", 172, 73, 13, sky)
    f.icon("heart", 262, 296, 12, (250, 90, 130)); f.round("89 bpm", 90, 141, 11, white, True)
    def hand(turn, start, end, w):
        im = Image.new("RGBA", (S, S)); d = ImageDraw.Draw(im); d.rounded_rectangle([C - 3 * K, C - start * K, C + 3 * K, C], 2, fill=white); d.rounded_rectangle([C - w * K, C - end * K, C + w * K, C - start * K], w * K, fill=white); d.rounded_rectangle([C - (w - 4) * K, C - (end - 4) * K, C + (w - 4) * K, C - (start + 4) * K], (w - 4) * K, fill=(6, 6, 7))
        im = im.rotate(-turn, Image.BICUBIC); f.im.paste(im, (0, 0), im)
    hand(304, 30, 126, 9); hand(51.5, 30, 214, 9); f.d.ellipse([C - 7 * K, C - 7 * K, C + 7 * K, C + 7 * K], fill=(240, 40, 40)); f.save(path)
def chrono(path, second=True, cut=0):
    """An analog dial with a digital time to the second, round buttons with only an icon, and a hand across the date."""
    f = Face((0, 0, 0)); white, red, C = (240, 240, 240), (225, 55, 50), S / 2
    for i in range(120):
        a = math.radians(i * 3); major = i % 10 == 0; r0, r1 = (206, 223)
        f.d.line([C + r1 * K * math.sin(a), C - r1 * K * math.cos(a), C + r0 * K * math.sin(a), C - r0 * K * math.cos(a)], fill=white if major else (95, 95, 95), width=(4 if major else 2) * K)
    for x, y in ((122, 232), (345, 232), (233, 343)): f.d.ellipse([(x - 60) * K, (y - 60) * K, (x + 60) * K, (y + 60) * K], fill=(26, 26, 26))
    f.text("10:09:30", 233, 130, 29, white, "sans"); f.text("TUE", 233, 335, 18, red, "sansr"); f.text("19", 233, 376, 36, white, "sans")
    f.icon("run", 122, 232, 64, (160, 240, 20))
    d = f.d; h = [(345 + 40 * 16 * math.sin(t / 50) ** 3 / 16, 230 - 36 * (13 * math.cos(t / 50) - 5 * math.cos(t / 25) - 2 * math.cos(3 * t / 50) - math.cos(4 * t / 50)) / 15) for t in [*range(0, 95), *range(130, 315)]]
    for x, y in h: d.ellipse([(x - 4) * K, (y - 4) * K, (x + 4) * K, (y + 4) * K], fill=(235, 65, 40))
    def hand(turn, start, end, w):
        im = Image.new("RGBA", (S, S)); d = ImageDraw.Draw(im); d.rectangle([C - 3 * K, C - start * K, C + 3 * K, C], fill=white); d.rounded_rectangle([C - w * K, C - end * K, C + w * K, C - start * K], w * K, fill=white)
        im = im.rotate(-turn, Image.BICUBIC); f.im.paste(im, (0, 0), im)
    hand(306, 24, 120, 8); hand(56, 24, 200, 8)
    if second or cut: d.rectangle([C - 1.25 * K, C - 38 * K, C + 1.25 * K, C + 218 * K], fill=red if second else (20, 20, 20))
    f.d.ellipse([C - 5 * K, C - 5 * K, C + 5 * K, C + 5 * K], fill=red); f.save(path)
FACES = {"chrono": chrono, "chronocut": lambda p: chrono(p, False, 3), "stack": stack, "bands": panel, "slant": slant, "dial": dial}
if __name__ == "__main__":
    for name, draw in FACES.items(): draw(name + ".png")
