import re, subprocess, sys, time, os
def sh(*a, **k): return subprocess.run(["adb", *a], capture_output=True, timeout=90, **k).stdout
P = "dev.faceforge.app"; n = 0
os.makedirs("shots", exist_ok=True)
log = open("shots/log.txt", "w")
def say(*a): print(*a, flush=True); print(*a, file=log, flush=True)
def dump():
    for _ in range(5):
        sh("shell", "rm", "-f", "/sdcard/u.xml"); sh("shell", "uiautomator", "dump", "/sdcard/u.xml")
        x = sh("shell", "cat", "/sdcard/u.xml").decode("utf8", "replace")
        if "<node" in x: return x
        time.sleep(2)
    return ""
def texts(): return [t or d for t, d in re.findall(r' text="([^"]*)".*? content-desc="([^"]*)"', dump()) if t or d]
def find(label):
    for node in re.findall(r"<node[^>]*>", dump()):
        if f'text="{label}"' in node or f'content-desc="{label}"' in node:
            b = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups()))
            if b[3] > b[1]: return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
def tap(label, tries=8):
    for i in range(tries):
        p = find(label)
        if p: sh("shell", "input", "tap", str(p[0]), str(p[1])); time.sleep(2); say("tapped", label); return
        if i > 1: sh("shell", "input", "swipe", "540", "1800", "540", "900", "400")
        time.sleep(1)
    shot("missing"); say("FAIL: not found", label, texts()); sys.exit(1)
def shot(name):
    global n; n += 1
    open(f"shots/{n:02d}-{name}.png", "wb").write(sh("exec-out", "screencap", "-p")); say(name, texts())
def check(ok, what):
    say("PASS" if ok else "FAIL", what)
    if not ok: shot("failed"); sys.exit(1)
def wait(label, secs=60):
    end = time.time() + secs
    while time.time() < end:
        if label in texts(): return True
        time.sleep(1)
    return False
want, PART = sys.argv[1:3]
sh("shell", "settings", "put", "global", "hide_error_dialogs", "1")  # a slow emulator reports its own System UI
sh("logcat", "-c")
sh("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity")
def settings(): tap("Menu"); tap("Settings"); time.sleep(1)
def back(): sh("shell", "input", "keyevent", "4"); time.sleep(2)
def pixel(x, y):
    from PIL import Image; import io
    return Image.open(io.BytesIO(sh("exec-out", "screencap", "-p"))).convert("RGB").getpixel((x, y))
def down(): sh("shell", "input", "swipe", "540", "1700", "540", "900", "300"); time.sleep(2)
def up(): sh("shell", "input", "swipe", "540", "1000", "540", "1300", "300"); time.sleep(2)
check(wait("My Faces"), "app opens")
if PART not in ("look", "themes"):
    settings(); t = texts()
    for _ in range(4):
        if "Build number" in t: break
        sh("shell", "input", "swipe", "15", "1900", "15", "700", "300"); time.sleep(2); t = texts()
    check("Build number" in t and want in t, f"Settings shows build {want}")
    check("My Faces" not in t, "screen behind Settings is hidden from screen readers"); back()
    check("My Faces" in texts(), "system back closes Settings")
def swipes(k):
    for _ in range(k): sh("shell", "input", "swipe", "540", "1900", "540", "700", "300")
    time.sleep(4)
import json; known = {f["name"] for f in json.load(open("gallery/catalog.json"))["faces"]}
if os.path.exists("ci/gallery-offline"):
    check("Try again" in texts(), "gallery explains a failed download"); shot("gallery-error"); sys.exit(0)
for _ in range(15):
    if any("Open source (" in t for t in texts()): break
    time.sleep(1)
check(any("Open source (" in t for t in texts()), "gallery loads")
check(not any("Free faces" in t for t in texts()), "tutorial text is gone"); time.sleep(8); shot("gallery")
# The published app reads the real community list, which this check must leave alone.
if PART == "community":
    tap("Community (3)"); time.sleep(8); shot("community")
    tap("Stand-in one"); time.sleep(5); shot("community-face"); t = texts()
    check(any("from amazfitwatchfaces.com" in x for x in t) and "Italian" in t, "linked face downloads and shows its versions")
    tap("Italian"); time.sleep(5); shot("community-version")
    check("Install on your watch" in texts(), "other version downloads")
    for _ in range(3): sh("shell", "input", "swipe", "540", "1800", "540", "700", "300")
    time.sleep(1); check("Use online link" not in texts(), "linked face is never uploaded")
    sh("shell", "input", "keyevent", "4"); time.sleep(2)
    tap("Stand-in web page"); time.sleep(4); shot("community-blocked")
    check("Open its page" in texts(), "blocked download offers the page"); tap("OK")
    tap("Stand-in missing"); time.sleep(4); check(any("404" in x for x in texts()), "missing file is explained"); tap("OK")
if PART == "count":
    check("Community (241)" in texts(), "app lists 241 community faces")
if PART == "look":
    check("Back" not in texts(), "home has no back arrow")
    down(); check(not find("My Faces") and not find("AmazWatch"), "bars hide when scrolling down"); shot("scrolled-down")
    up(); check(find("My Faces") and find("AmazWatch"), "bars return when scrolling up"); shot("scrolled-up")
    for _ in range(3): up()
    tap("Add to Favorites"); shot("hearted")
    first = [t for t in texts() if t in known][0]; second = [t for t in texts() if t in known][1]
    tap(second); time.sleep(4); shot("face"); tap("Add to Favorites"); down(); shot("face-scrolled"); down()
    tap("Add to My Faces"); shot("face-end"); check("Remove from My Faces" in texts(), "face can be added by hand"); back()
    tap("Favorites"); time.sleep(1); shot("favorites"); t = texts(); check(first in t and second in t, "favorites lists both faces")
    tap("My Faces"); time.sleep(1); shot("items"); check(second in texts() and first not in texts(), "My Faces lists the added face")
    tap("Back"); check("Install a downloaded face" not in texts() and first in texts(), "arrow returns to Favorites")
    tap("Back"); check("Back" not in texts() and any("Open source (" in t for t in texts()), "arrow returns to Gallery")
    tap("Create"); shot("create"); back(); check("Back" not in texts(), "system back leaves Create")
if PART == "themes":
    first = [t for t in texts() if t in known][0]; second = first
    tap("Add to Favorites"); tap(first); time.sleep(4); down(); down(); tap("Add to My Faces"); back()
    settings(); shot("settings"); check(want in texts(), "build number"); tap("Dark"); time.sleep(1); shot("settings-dark"); check(sum(pixel(20, 1500)) < 150, "dark theme")
    tap("3"); tap("Back"); time.sleep(4); shot("dark-3")
    xs = {re.search(r'bounds="\[(\d+),', n).group(1) for n in re.findall(r"<node[^>]*>", dump()) if 'clickable="true"' in n and re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n) and 200 < int(re.search(r'bounds="\[(\d+),\d+\]\[(\d+)', n).group(2)) - int(re.search(r'bounds="\[(\d+)', n).group(1)) < 400}
    say("card columns", xs)
    down(); shot("dark-3-scrolled"); up()
    tap("Favorites"); shot("dark-favorites"); tap(second); time.sleep(3); shot("dark-face"); tap("Back"); check(first in texts(), "face page returns to Favorites")
    tap("My Faces"); tap(second); time.sleep(3); check("Install over Bluetooth" in texts(), "saved face opens again"); back()
    tap("Create"); shot("dark-create")
    sh("shell", "am", "force-stop", P); sh("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity"); wait("My Faces"); time.sleep(5)
    check(sum(pixel(4, 1500)) < 150, "dark theme is remembered"); tap("Favorites"); check(first in texts(), "favorites are remembered")
    tap("My Faces"); check(second in texts(), "My Faces is remembered"); tap("Gallery")
    settings(); tap("Light"); time.sleep(1); tap("Back"); shot("light-3"); check(sum(pixel(4, 1500)) > 700, "light theme")
    settings(); tap("System"); tap("2"); sh("shell", "cmd", "uimode", "night", "yes"); time.sleep(3); shot("system-dark"); check(sum(pixel(20, 1500)) < 150, "system theme follows dark phone")
    sh("shell", "cmd", "uimode", "night", "no"); time.sleep(3); check(sum(pixel(20, 1500)) > 700, "system theme follows light phone")
    tap("Back"); shot("light-2")
    tap("Search"); sh("shell", "input", "text", "echo"); time.sleep(2); shot("search"); check("Echo" in texts() and "ASCII" not in texts(), "search filters")
    back(); back(); check("Open source (60)" in texts(), "search closes")
    tap("Sort and layout"); time.sleep(1); shot("sheet"); tap("Maker"); back(); time.sleep(1); shot("by-maker"); check("EveryMeter" in texts(), "sorted by maker"); tap("Sort and layout"); tap("Default"); back()
    settings(); tap("Wallpaper colors"); tap("Back"); time.sleep(1); shot("wallpaper")
    tap("Menu"); shot("menu"); back(); y = find("Community (241)")[1]; sh("shell", "input", "swipe", "900", str(y), "200", str(y), "400"); time.sleep(1); tap("More"); shot("more"); back()
    tap("Community (241)"); time.sleep(2); check(not any("Free faces" in t for t in texts()), "no tutorial text on Community")
if PART == "own":
    tap("My Faces"); shot("own-items-empty")
    sh("shell", "mkdir", "-p", "/sdcard/Download/flarix/inner")
    subprocess.run(["unzip", "-qo", "ci/site/device.zip", "-d", "face"]); sh("push", "face/.", "/sdcard/Download/flarix/")
    sh("push", "ci/site/device.zip", "/sdcard/Download/My-face.zip")
    tap("Install a downloaded face"); shot("own-dialog"); tap("Folder"); time.sleep(4); shot("own-folder-picker")
    def pick_into(name):
        """From the storage root, Recents or the folder used last."""
        if name not in texts():
            if "Download" not in texts():
                tap("Show roots"); tap([t for t in texts() if t.startswith("sdk_")][-1])
            tap("Download")
        say(texts()); tap(name); time.sleep(2)
    pick_into("flarix"); shot("own-folder"); tap("USE THIS FOLDER" if find("USE THIS FOLDER") else "Use this folder"); time.sleep(2)
    tap("ALLOW" if find("ALLOW") else "Allow"); time.sleep(4); shot("own-folder-install")
    check("From your phone" in texts() and "Install over Bluetooth" in texts(), "extracted folder opens the install screen")
    sh("shell", "input", "keyevent", "4"); time.sleep(2)
    tap("Install a downloaded face"); tap("Zip file"); time.sleep(4); pick_into("My-face.zip"); time.sleep(4); shot("own-zip-install")
    check("From your phone" in texts(), "downloaded zip opens the install screen")
    down(); down(); tap("Add to My Faces"); back(); shot("own-items"); check("From your phone" in texts(), "downloaded face is kept in My Faces")
    sh("shell", "input", "keyevent", "4"); time.sleep(2)
if PART == "gallery":
    swipes(1); shot("gallery-scrolled"); swipes(14); shot("gallery-end")
    name = [t for t in texts() if t in known][-1]
    tap(name); time.sleep(5)
    check(any("· GPL" in t or "· MIT" in t for t in texts()), "tapped face opens the install screen: " + name); shot("gallery-face")
    tap("Install over Bluetooth"); tap("Allow"); time.sleep(3); shot("gallery-bluetooth")
    check(any("found" in t or "Turn on Bluetooth" in t for t in texts()), "explains that no watch is connected")
    tap("Use online link"); time.sleep(3)
    for _ in range(4): sh("shell", "input", "swipe", "540", "900", "540", "1800", "200")
    tap("Save and open Zepp"); time.sleep(2)
    names = sorted(sh("shell", "ls", "/sdcard/Pictures/AmazWatch").decode().split())
    sh("pull", "/sdcard/Pictures/AmazWatch/" + names[-1], "qr.png")
    link = subprocess.run(["zbarimg", "-q", "--raw", "qr.png"], capture_output=True, text=True).stdout.strip(); say(link)
    r = subprocess.run(["curl", "-sSL", "-o", "g.zpk", "-w", "%{http_code}", link.replace("zpkd1://", "https://")], capture_output=True, text=True)
    check(r.stdout == "200" and "device.zip" in subprocess.run(["unzip", "-l", "g.zpk"], capture_output=True, text=True).stdout, "online link of a gallery face works")
    sh("shell", "input", "keyevent", "4"); time.sleep(2); shot("gallery-back")
    check(name in texts(), "back returns to the same place in the gallery")
if PART == "share":
    sh("push", "ci/site/device.zip", "/sdcard/Download/My-face.zip")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    rows = sh("shell", "content", "query", "--uri", "content://media/external/file", "--projection", "_id:_display_name").decode(); say(rows[-300:])
    uri = "content://media/external/file/" + re.search(r"_id=(\d+), _display_name=My-face.zip", rows).group(1)
    for action, extra in (("VIEW", ["-d", uri]), ("SEND", ["--eu", "android.intent.extra.STREAM", uri])):
        sh("shell", "am", "force-stop", P)
        say(sh("shell", "am", "start", "-W", "--grant-read-uri-permission", "-a", "android.intent.action." + action, "-t", "application/zip", *extra, "-n", f"{P}/.MainActivity").decode())
        time.sleep(5); shot(action.lower())
        check("From your phone" in texts(), f"zip opens in the app with {action}")
def start(): sh("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity"); wait("My Faces"); time.sleep(4)
def edited(expect):
    """Waits until the editor has settled."""
    check(wait("Edit face", 90), expect)
    for _ in range(90):
        if not {"Detecting parts", "Matching fonts"} & set(texts()): break
        time.sleep(1)
    time.sleep(2)
def rename(name):
    for _ in range(4):
        m = [n for n in re.findall(r"<node[^>]*>", dump()) if "EditText" in n]
        if m: break
        sh("shell", "input", "swipe", "540", "1900", "540", "1100", "400"); time.sleep(1)
    b = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', m[0]).groups()))
    sh("shell", "input", "tap", str(b[2] - 60), str((b[1] + b[3]) // 2)); time.sleep(1)
    sh("shell", "input", "keyevent", "123"); [sh("shell", "input", "keyevent", *["67"] * 10) for _ in range(3)]
    sh("shell", "input", "text", name); time.sleep(1); back()
if PART == "items":
    first, second = [t for t in texts() if t in known][:2]
    for name in (first, second): tap(name); time.sleep(4); down(); down(); tap("Add to My Faces"); back()
    tap("My Faces"); time.sleep(2); shot("items-2"); t = texts()
    check(all(f"{w} {n}" in t for w in ("Edit", "Remove") for n in (first, second)), "every face has edit and remove")
    tap("Remove " + second); shot("remove-dialog"); check("It stays on your watch." in texts(), "removing is explained")
    tap("Cancel"); check("Remove " + second in texts(), "cancel keeps the face")
    tap("Remove " + second); tap("Remove"); time.sleep(1); t = texts(); shot("removed"); check("Remove " + second not in t and "Remove " + first in t, "only that face is removed")
    tap("Edit " + first); check(wait("Detect parts"), "a gallery face opens as a picture"); time.sleep(1); shot("gallery-crop")
    tap("Detect parts"); edited("its parts are looked for"); shot("gallery-edit")
    rename("Mine"); shot("renamed"); tap("Build watch face"); check(wait("Install over Bluetooth", 90), "the copy builds"); time.sleep(1); shot("copy-install")
    maker = [t for t in texts() if t != "Made by you"]; check("Mine" in maker, "the copy has its new name")
    back()
    if "Edit parts" in texts(): back()
    if "Fit to circle" in texts(): back()
    time.sleep(1); shot("copy-in-items"); t = texts(); check("Edit Mine" in t and "Edit " + first in t, "copy and original are both in My Faces")
    sh("shell", "am", "force-stop", P); start(); tap("My Faces"); time.sleep(1)
    tap("Edit Mine"); edited("the copy opens in the editor right away"); check("Detect parts" not in texts(), "no cropping again"); shot("draft-edit")
    before = [t for t in texts() if t not in ("Back", "Menu")]; say("draft", before)
    rename("Again"); tap("Build watch face"); check(wait("Install over Bluetooth", 90), "the edited face builds"); back(); shot("back-to-editor"); check("Edit parts" in texts(), "back returns to the editor"); back(); time.sleep(1); shot("replaced")
    t = texts(); check("Edit Again" in t and "Edit Mine" not in t, "the edit replaces the earlier version")
    sh("root"); time.sleep(5); sh("wait-for-device"); say(sh("shell", "ls -la /data/data/%s/files/items" % P).decode())
    sh("shell", "rm /data/data/%s/files/items/*.json" % P); tap("Edit Again"); edited("a face without a draft opens too"); shot("older-face"); back(); time.sleep(1)
    check("Edit Again" in texts(), "back leaves it as it was")
    tap("Sort and layout"); time.sleep(1); tap("3"); back(); time.sleep(1); shot("items-3"); check("Edit Again" in texts() and "Remove Again" in texts(), "three per row has both icons")
    settings(); tap("Dark"); tap("Back"); time.sleep(1); shot("items-3-dark")
    tap("Gallery"); time.sleep(2); shot("gallery-plain"); check(not any(t.startswith("Edit ") for t in texts()), "gallery has no edit icons")
def block_clock(path):
    """A light face with big angular digits, which text recognition fails to read."""
    from PIL import Image, ImageDraw
    im = Image.new("RGB", (466, 466), "white"); d = ImageDraw.Draw(im); x = 100
    d.ellipse([4, 4, 461, 461], outline="black", width=14); d.rectangle([60, 140, 400, 270], outline="gray", width=2)
    bars = {"a": (0, 0, 51, 14), "g": (0, 32, 51, 46), "d": (0, 65, 51, 79), "b": (37, 0, 51, 44), "c": (37, 35, 51, 79), "f": (0, 0, 14, 44), "e": (0, 35, 14, 79)}
    for c in "10:26":
        if c == ":": d.rectangle([x, 188, x + 15, 203], fill="black"); d.rectangle([x, 222, x + 15, 237], fill="black"); x += 28; continue
        for b in {"0": "abcdef", "1": "bc", "2": "abged", "6": "acdefg"}[c]: l, t, r, e = bars[b]; d.rectangle([x + l, 165 + t, x + r, 165 + e], fill="black")
        x += 62
    d.text((190, 95), "FRI 18 DEC", fill="black", font_size=20); d.text((150, 300), "49%", fill="black", font_size=24); d.text((250, 300), "1,979", fill="black", font_size=24)
    im.save(path)
def panel_face(path):
    """A panel face like the ones people pick: small values with labels, icons and three kinds of progress bar, slightly blurred."""
    import urllib.request, math
    from PIL import Image, ImageDraw, ImageFont, ImageFilter
    if not os.path.exists("cp.ttf"): urllib.request.urlretrieve("https://raw.githubusercontent.com/google/fonts/main/ofl/chakrapetch/ChakraPetch-Bold.ttf", "cp.ttf")
    S = 972; im = Image.new("RGB", (S, S), "black"); d = ImageDraw.Draw(im)
    ink, line, pale, hot = (38, 34, 30), (196, 198, 202), (221, 222, 225), (250, 92, 18)
    F = lambda size: ImageFont.truetype("cp.ttf", size)
    def text(s, box, color=ink):  # fits the text's own height and left edge into the box
        size = 10
        while True:
            l, t, r, b = d.textbbox((0, 0), s.replace(",", ""), font=F(size))
            if b - t >= box[3] - box[1]: break
            size += 1
        d.text((box[0] - l, box[1] - t), s, font=F(size), fill=color)
    d.ellipse([10, 10, 962, 962], fill=(28, 28, 28)); d.ellipse([42, 36, 938, 932], fill=(246, 247, 250)); cx, cy = 490, 484
    for i in range(120):
        a = i * math.pi / 60; r = 412 if i % 10 == 0 else 420
        d.line([cx + 438 * math.sin(a), cy - 438 * math.cos(a), cx + r * math.sin(a), cy - r * math.cos(a)], fill="black", width=7 if i % 10 == 0 else 3)
    d.ellipse([cx - 403, cy - 403, cx + 403, cy + 403], outline=line, width=2); d.arc([cx - 404, cy - 404, cx + 404, cy + 404], -90, 0, fill=hot, width=4)
    d.rectangle([143, 285, 838, 575], outline=line, width=2); d.rectangle([318, 575, 664, 836], outline=line, width=2); d.line([100, 707, 880, 707], fill=line, width=2)
    text("FRI", (360, 217, 432, 252)); text("18", (455, 217, 503, 252)); text("DEC", (528, 217, 624, 252)); text("10:26", (217, 345, 797, 515))
    text("60", (168, 610, 230, 646)); text("BPM", (242, 632, 281, 645)); text("HEART RATE", (166, 667, 278, 680), (150, 152, 156))
    text("49%", (342, 610, 450, 646)); text("20°", (690, 610, 765, 646)); text("WEATHER", (687, 665, 775, 678), (150, 152, 156))
    text("1,979", (342, 740, 462, 776)); text("STEPS", (341, 796, 399, 809), (150, 152, 156))
    d.rectangle([608, 600, 638, 616], outline=ink, width=3); [d.rectangle([613 + 6 * i, 605, 615 + 6 * i, 611], fill=ink) for i in range(3)]
    d.polygon([(285, 620), (274, 609), (275, 601), (282, 600), (285, 604), (289, 600), (296, 601), (296, 609)], outline=ink)
    for i in range(14): d.rounded_rectangle([340 + 22 * i, 663, 356 + 22 * i, 684], 2, fill=hot if i < 7 else pale)
    for j in range(6):
        for i in range(6): d.rectangle([564 + 14.5 * i, 803 - 14.5 * j, 572 + 14.5 * i, 811 - 14.5 * j], fill=hot if j == 0 or (j == 1 and i == 0) else pale)
    im.resize((466, 466), Image.LANCZOS).filter(ImageFilter.GaussianBlur(0.5)).resize((S, S), Image.BICUBIC).save(path)
def label_face(path):
    """A dark face with a label behind the battery level and a step count without one."""
    import urllib.request
    from PIL import Image, ImageDraw, ImageFont
    for _ in range(6):
        if os.path.exists("cp.ttf"): break
        try: urllib.request.urlretrieve("https://raw.githubusercontent.com/google/fonts/main/ofl/chakrapetch/ChakraPetch-Bold.ttf", "cp.ttf")
        except OSError: time.sleep(10)
    im = Image.new("RGB", (932, 932), "black"); d = ImageDraw.Draw(im); d.ellipse([2, 2, 930, 930], fill=(28, 18, 34))
    F = lambda size: ImageFont.truetype("cp.ttf", size)
    d.text((466, 330), "10:26", font=F(230), fill=(240, 240, 250), anchor="mm")
    d.text((466, 560), "8,523", font=F(64), fill=(190, 175, 225), anchor="mm")
    d.text((466, 740), "86% BATTERY", font=F(58), fill=(190, 175, 225), anchor="mm"); im.save(path)
def pixel_face(path):
    """A black face with a written date, seconds, AM/PM and values that only their icons explain."""
    import io, cairosvg
    from PIL import Image, ImageDraw, ImageFont
    def get(url, to):
        for _ in range(6):
            if os.path.exists(to): break
            subprocess.run(["curl", "-fsSL", "-o", to, url]) 
    get("https://raw.githubusercontent.com/google/fonts/main/ofl/outfit/Outfit%5Bwght%5D.ttf", "outfit.ttf")
    k = 2; im = Image.new("RGB", (932, 932), "black"); d = ImageDraw.Draw(im)
    def font(h):
        f = ImageFont.truetype("outfit.ttf", 100); f.set_variation_by_axes([500]); l, t, r, b = f.getbbox("0"); f = ImageFont.truetype("outfit.ttf", 100 * h * k / (b - t)); f.set_variation_by_axes([500]); return f
    def text(s, x, base, h, color, anchor="ms"): d.text((x * k, base * k), s, font=font(h), fill=color, anchor=anchor)
    def icon(name, x, y, h, color):
        get("https://raw.githubusercontent.com/Templarian/MaterialDesign-SVG/master/svg/" + name + ".svg", name + ".svg")
        mark = Image.open(io.BytesIO(cairosvg.svg2png(url=name + ".svg", output_width=400, output_height=400))).convert("RGBA").getchannel("A")
        mark = mark.crop(mark.getbbox()); mark = mark.resize((round(mark.width * h * k / mark.height), h * k), Image.LANCZOS)
        im.paste(Image.new("RGB", mark.size, color), (round(x * k - mark.width / 2), round((y - h / 2) * k)), mark)
    blue, white = (86, 180, 240), (255, 255, 255)
    text("50", 157, 109, 20, blue); icon("watch-variant", 187, 99, 22, blue); icon("cellphone", 281, 99, 22, blue); text("50", 311, 109, 20, blue)
    text("Monday, October 17", 233, 147, 21, white); text("10:09", 236, 252, 86, white); text("PM", 49, 252, 18, white); text("38", 415, 252, 18, white)
    for name, x, s, color in (("walk", 82, "2567", (60, 130, 230)), ("weather-partly-cloudy", 183, "22\u00b0C", (240, 200, 60)), ("fire", 283, "865", (90, 160, 80)), ("calendar", 384, "43", (220, 70, 60))): icon(name, x, 296, 32, color); text(s, x, 339, 18, color)
    im.save(path)
def sports_face(path):
    """A dark sports face with a two-tone clock, small values with captions, a second time zone and battery dots on a curve."""
    import urllib.request, math
    from PIL import Image, ImageDraw, ImageFont, ImageFilter
    for name, at in (("na.ttf", "newamsterdam/NewAmsterdam-Regular.ttf"), ("sg.ttf", "specialgothiccondensedone/SpecialGothicCondensedOne-Regular.ttf")):
        for _ in range(6):
            if os.path.exists(name): break
            try: urllib.request.urlretrieve("https://raw.githubusercontent.com/google/fonts/main/ofl/" + at, name)
            except OSError: time.sleep(10)
    S = 932; im = Image.new("RGB", (S, S), (32, 32, 32)); d = ImageDraw.Draw(im); d.ellipse([0, 0, S - 1, S - 1], fill=(14, 14, 14))
    grey, white, hot = (165, 165, 165), (222, 222, 222), (205, 112, 28)
    def text(s, x, y, h, color, font="na.ttf", to=d):
        size = 10
        while True:
            f = ImageFont.truetype(font, size); l, t, r, b = f.getbbox("0" if s[0].isdigit() else s)
            if b - t >= h: break
            size += 1
        to.text((x - f.getbbox(s)[0], y - t), s, font=f, fill=color); return x + f.getbbox(s)[2] - f.getbbox(s)[0]
    for i in range(60):
        a = i * math.pi / 30; r = 430 if i % 5 else 415
        d.line([S / 2 + 455 * math.sin(a), S / 2 - 455 * math.cos(a), S / 2 + r * math.sin(a), S / 2 - r * math.cos(a)], fill=white, width=4 if i % 5 else 16)
    text("KM", 302, 118, 26, hot, "sg.ttf"); text("6.5", 370, 106, 36, grey); d.rectangle([463, 95, 466, 146], fill=hot); text("4", 524, 106, 36, grey); text("MI", 588, 118, 26, hot, "sg.ttf")
    text("8523", 392, 176, 62, grey); text("STEPS", 426, 258, 26, hot, "sg.ttf"); text("LON", 670, 177, 26, hot, "sg.ttf"); text("18:49", 172, 230, 48, white); text("10:09", 646, 230, 48, white)
    mask = Image.new("L", (S, S)); m = ImageDraw.Draw(mask)
    for s, x in (("1", 110), ("0", 222), ("0", 498), ("9", 690)): text(s, x, 306, 318, 255, to=m)
    m.rounded_rectangle([412, 404, 458, 454], 6, fill=255); m.rounded_rectangle([412, 476, 458, 528], 6, fill=255)
    tones = Image.new("RGB", (S, S)); t = ImageDraw.Draw(tones)
    for y in range(S):
        k = (y - 306) / 102 if y < 408 else (y - 408) / 216; k = min(1, max(0, k)); a, b = (((255, 98, 25), (255, 150, 92)) if y < 408 else ((150, 60, 0), (255, 85, 0)))
        t.line([0, y, S, y], fill=tuple(int(p + (q - p) * k) for p, q in zip(a, b)))
    im.paste(tones, mask=mask); text("AM", 414, 334, 34, white, "sg.ttf")
    text("WED", 248, 656, 38, white, "sg.ttf"); text("28", 428, 644, 62, white); text("FEB", 602, 656, 38, white, "sg.ttf"); d.rectangle([372, 672, 402, 678], fill=hot); d.rectangle([528, 672, 558, 678], fill=hot)
    d.polygon([(470, 726), (448, 762), (464, 762), (462, 788), (484, 750), (468, 750)], fill=hot)
    for i in range(10):
        a = math.radians(209 - 6.45 * i); x, y = S / 2 + 372 * math.sin(a), S / 2 - 372 * math.cos(a)
        d.ellipse([x - 15, y - 15, x + 15, y + 15], outline=(100, 100, 100), width=4, fill=(100, 100, 100) if i < 7 else None)
    im.filter(ImageFilter.GaussianBlur(1.2)).save(path)
def figure_face(path):
    """A drawn figure whose arms show ten past ten, on a dial with numerals and a date."""
    import math
    from PIL import Image, ImageDraw, ImageFont
    S = 1864; k = 4; im = Image.new("RGB", (S, S), "black"); d = ImageDraw.Draw(im); c = 233
    for r in range(200, 0, -1): v = int(120 * (1 - r / 200)); d.ellipse([(c - r) * k, (c - r) * k, (c + r) * k, (c + r) * k], fill=(v, v, v))
    F = lambda n: ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", n * k)
    for i in range(1, 13): a = math.radians(i * 30); d.text(((c + 176 * math.sin(a)) * k, (c - 176 * math.cos(a)) * k), str(i), font=F(32), fill=(245, 235, 215), anchor="mm")
    for i in range(60):
        a = math.radians(i * 6); d.line([((c + r * math.sin(a)) * k, (c - r * math.cos(a)) * k) for r in (204, 216)], fill="white" if i % 5 == 0 else "gray", width=(4 if i % 5 == 0 else 2) * k)
    d.text((282 * k, 233 * k), "MON, FEB 17", font=F(13), fill="white", anchor="lm")
    def dot(x, y, r, f): d.ellipse([(x - r) * k, (y - r) * k, (x + r) * k, (y + r) * k], fill=f)
    def stroke(points, w, f):
        for (x0, y0), (x1, y1) in zip(points, points[1:]):
            n = int(max(abs(x1 - x0), abs(y1 - y0)) * 2) + 1
            for i in range(n + 1): dot(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n, w / 2, f)
    for s in (-1, 1):
        q = [((1-t)**2*20 + 2*t*(1-t)*60 + t*t*88, (1-t)**2*225 + 2*t*(1-t)*222 + t*t*200) for t in [i / 20 for i in range(21)]]
        stroke([(c + s * x, y) for x, y in q], 15, "black")
        for grow, f in ((3, "black"), (0, "white")): dot(c + s * 98, 187, 21 + grow, f); stroke([(c + s * 98, 180), (c + s * 128, 155)], 11 + 2 * grow, f)
    def oval(x, y, w, h, f):
        for g, col in ((3, "black"), (0, f)): d.ellipse([(x - g) * k, (y - g) * k, (x + w + g) * k, (y + h + g) * k], fill=col)
    oval(195, 200, 76, 110, (208, 40, 40)); oval(188, 115, 90, 95, (240, 200, 144)); oval(165, 330, 62, 32, (240, 184, 48)); oval(239, 330, 62, 32, (240, 184, 48))
    for x in (205, 238): d.rectangle([x * k, 290 * k, (x + 24) * k, 338 * k], fill=(128, 72, 32))
    for x in (215, 251): oval(x - 7, 140, 14, 22, "white"); dot(x, 155, 5, "black")
    im.resize((932, 932), Image.LANCZOS).save(path)
def twist(cx, cy, r, start, turn, grow=1.0):
    """Two fingers opposite each other, turning by some degrees."""
    import math
    dev = re.search(r"add device \d+: (\S+)\n\s+name:\s+\"virtio_input_multi_touch_1\"", sh("shell", "getevent", "-p").decode()).group(1)
    L = []; ev = lambda t, c, v: L.append(f"sendevent {dev} {t} {c} {v}")
    def put(slot, a, rr): x = cx + rr * math.sin(math.radians(a)); y = cy - rr * math.cos(math.radians(a)); ev(3, 47, slot); ev(3, 53, int(x / 1080 * 32767)); ev(3, 54, int(y / 2340 * 32767))
    for slot in (0, 1): ev(3, 47, slot); ev(3, 57, slot + 5); put(slot, start + 180 * slot, r); ev(3, 58, 50)
    ev(1, 330, 1); ev(0, 0, 0)
    for i in range(1, 21):
        for slot in (0, 1): put(slot, start + 180 * slot + turn * i / 20, r * (1 + (grow - 1) * i / 20))
        ev(0, 0, 0)
    for slot in (0, 1): ev(3, 47, slot); ev(3, 57, -1)
    ev(1, 330, 0); ev(0, 0, 0)
    open("t.sh", "w").write("\n".join(L)); sh("push", "t.sh", "/data/local/tmp/t.sh"); say("twist", sh("shell", "sh", "/data/local/tmp/t.sh").decode()[-200:]); time.sleep(1)
if PART in ("make", "clock", "panel", "figure", "sports", "save", "label"):
    for _ in range(14): sh("shell", "input", "swipe", "540", "700", "540", "1900", "200")
    time.sleep(1)
    sh("shell", "rm", "-rf", "/sdcard/Pictures/AmazWatch")  # so the newest picture is the face, not the QR code
    if PART == "clock": block_clock("clock.png"); sh("push", "clock.png", "/sdcard/Pictures/face.png")
    elif PART == "figure": sh("root"); time.sleep(5); sh("wait-for-device"); figure_face("figure.png"); sh("push", "figure.png", "/sdcard/Pictures/face.png")
    elif PART == "sports": sports_face("sports.png"); sh("push", "sports.png", "/sdcard/Pictures/face.png")
    elif PART == "label": label_face("label.png"); sh("push", "label.png", "/sdcard/Pictures/face.png")
    elif PART in ("panel", "save"): panel_face("panel.png"); sh("push", "panel.png", "/sdcard/Pictures/face.png")
    else: sh("push", "sample/preview.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    tap("Create"); shot("create"); tap("Choose image or GIF"); time.sleep(4); shot("picker")
    m = [n for n in re.findall(r"<node[^>]*>", dump()) if re.search(r'content-desc="(Photo|Media|Screenshot)[^"]* (on|taken)', n)]
    if not m: say("FAIL picker", dump()[:6000]); sys.exit(1)
    x = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', m[0]).groups()))
    sh("shell", "input", "tap", str((x[0] + x[2]) // 2), str((x[1] + x[3]) // 2)); time.sleep(2)
    check(wait("Detect parts"), "picked picture opens in crop")
    sh("shell", "input", "swipe", "300", "900", "480", "1000", "500"); time.sleep(1); shot("crop-moved")
    if PART == "figure":
        tap("Reset"); y = find("Drag, pinch or twist")[1] + 480
        twist(540, y, 200, 45, 40, 1.4); shot("twist-on")
        tap("Reset"); tap("Rotate when pinching"); check("Drag or pinch" in texts(), "switch turns twisting off")
        twist(540, y, 200, 45, 40, 1.4); shot("twist-off")
    settings(); tap("Dark"); shot("settings-over-crop"); tap("Back"); shot("crop-after-settings")
    tap("Reset"); tap("Detect parts")
    wait("Edit parts", 90)
    for _ in range(90):
        if not {"Detecting parts", "Matching fonts"} & set(texts()): break
        time.sleep(1)
    check(not {"Detecting parts", "Matching fonts"} & set(texts()), "detection finishes"); time.sleep(2); shot("edit")
    if PART == "label":
        def touch(x, y):
            head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
            top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
            sh("shell", "input", "tap", str(int(54 + x * 972 / 466)), str(int(top + y * 972 / 466))); time.sleep(2)
        def box(): return list(map(int, re.search(r"x (\d+), y (\d+), (\d+) × (\d+)", " ".join(texts())).groups()))
        def field(): return [re.search(r'text="([^"]*)"', n).group(1) for n in re.findall(r"<node[^>]*>", dump()) if "EditText" in n][0]
        touch(250, 370); shot("battery"); t = texts(); check("Battery" in t and "Label" in t, "the battery level has a label field"); check(field() == "BATTERY", "the label in the picture is found: " + field())
        x, y, w, h = box(); check(w > 120, "the box holds the label"); level = x + w // 2
        touch(233, 281); t = texts(); check("Steps" in t and "Label" in t and field() == "", "steps have no label yet"); before = box()
        tap("Label"); sh("shell", "input", "text", "steps%stoday"); time.sleep(3); shot("typed"); check(field() == "STEPS TODAY", "typing gives capitals: " + field())
        if b"mInputShown=true" in sh("shell", "dumpsys", "input_method"): back()
        time.sleep(1); shot("steps"); after = box(); check(after[2] > before[2] * 2 and abs(after[0] + after[2] / 2 - before[0] - before[2] / 2) < 6, f"the box grows around its middle {before} {after}")
        nodes = lambda: [(n, list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups()))) for n in re.findall(r"<node[^>]*>", dump())]
        def press(b): sh("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(3)
        down(); shot("choose"); press([b for n, b in nodes() if 'text="Label"' in n][-1]); check("Before value" in texts() and "Size 100%" in texts(), "the label has its own look")
        tap("Before value"); at = find("Size 100%"); sh("shell", "input", "tap", "300", str(at[1] + 85)); time.sleep(3); shot("smaller"); check("Size 100%" not in texts(), "the size changes")
        low = find([t for t in texts() if t.startswith("Size ")][0])[1] + 250
        row = [b for n, b in nodes() if 'clickable="true"' in n and b[1] > low and abs((b[2] - b[0]) - (b[3] - b[1])) < 12]; say("swatches", row); press(row[4]); shot("colored")
        for _ in range(3): sh("shell", "input", "swipe", "25", "700", "25", "1900", "300")
        time.sleep(2); shot("styled"); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("preview"); back()
        touch(233, 165); t = texts(); check("Digital time" in t and "Label" not in t, "the clock has no label")
        back(); tap("Save"); check(wait("Edit My face", 90), "saved"); tap("Edit My face"); wait("Edit parts", 60); time.sleep(4); shot("reopened")
        touch(233, 281); check(field() == "STEPS TODAY", "the label is kept"); tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(1); shot("install")
        check(P not in sh("logcat", "-d", "-b", "crash").decode("utf8", "replace"), "no crash logged"); say("ALL PASSED"); sys.exit(0)
    if PART == "save":
        asked = lambda: "Save changes?" in texts()
        def found():
            wait("Edit parts", 90)
            for _ in range(90):
                if not {"Detecting parts", "Matching fonts"} & set(texts()): break
                time.sleep(1)
        def zero(): return 'checked="true"' in [n for n in re.findall(r"<node[^>]*>", dump()) if 'checkable="true"' in n][0]
        back(); check(not asked() and "Detect parts" in texts(), "nothing changed, so back asks nothing")
        tap("Detect parts"); found(); check(zero(), "zero is on"); tap("Leading zero"); time.sleep(3)
        back(); shot("ask"); check(asked(), "system back asks after a change")
        back(); check(not asked() and "Edit parts" in texts(), "back closes the question"); check(not zero(), "the change is still there")
        tap("Back"); check(asked(), "the arrow asks too"); tap("Cancel"); check("Edit parts" in texts() and not zero(), "Cancel goes on editing")
        tap("Back"); tap("Discard"); shot("discarded"); check("Detect parts" in texts() and not asked(), "Discard leaves the editor")
        tap("Detect parts"); found(); check(zero(), "the change is gone"); tap("Leading zero"); time.sleep(3)
        back(); tap("Save"); check(wait("Edit My face", 90), "Save puts the face in My Faces"); time.sleep(2); shot("saved")
        def edit(): tap("Edit My face"); check(wait("Edit parts", 60), "face opens"); time.sleep(4)
        edit(); shot("reopened"); check(not zero(), "the saved change is there"); back(); check(not asked() and "Edit My face" in texts(), "an unchanged face asks nothing")
        edit(); tap("Leading zero"); time.sleep(2); check(zero(), "zero is on again"); back(); check(asked(), "editing a saved face asks"); tap("Discard"); check(wait("Edit My face"), "back in My Faces")
        edit(); check(not zero(), "the discarded change is gone"); tap("Leading zero"); time.sleep(2); back(); tap("Save"); check(wait("Edit My face", 90), "saved again"); check(sum(t == "Edit My face" for t in texts()) == 1, "it is still one face")
        edit(); check(zero(), "the second save is there"); tap("Leading zero"); time.sleep(2); tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(2)
        back(); check("Edit parts" in texts(), "back to the editor"); back(); check(not asked() and "Edit My face" in texts(), "a built face from My Faces is saved already")
        tap("Create"); tap("Start empty"); time.sleep(2); back(); check(not asked() and "Start empty" in texts(), "an empty face asks nothing")
        tap("Start empty"); time.sleep(2); tap("Digital time"); time.sleep(3); tap("Build watch face"); check(wait("Install over Bluetooth", 90), "new face builds"); time.sleep(2)
        back(); check("Edit parts" in texts(), "back to the editor"); back(); shot("ask-built"); check(asked(), "a built face that is not in My Faces asks"); tap("Save"); check(wait("Edit My face", 90), "it is saved")
        check(P not in sh("logcat", "-d", "-b", "crash").decode("utf8", "replace"), "no crash logged"); say("ALL PASSED"); sys.exit(0)
    say(sh("logcat", "-d", "-s", "AmazWatch").decode("utf8", "replace")[-3000:])
    if PART == "panel":
        t = texts(); say(t)
        for part in ("Battery", "Heart rate", "Steps", "Temperature", "Weekday", "Month", "Day of month"): check(part not in t, part + " was found")
        # Tap the battery bar, the dots and the ring: each must open as a progress bar. The picture starts 12 dp under the hint.
        hint = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
        top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', hint).group(1)) + 40
        for name, x, y in (("battery bar", 54 + 420, top + 673), ("step dots", 54 + 603, top + 770), ("ring", 54 + 776, top + 198)):
            sh("shell", "input", "tap", str(x), str(y)); time.sleep(2); t = texts(); shot(name.replace(" ", "-"))
            check("Progress bar" in t, name + " is a progress bar")
            sh("shell", "input", "tap", "70", str(top + 20)); time.sleep(1)
    if PART == "figure":
        t = texts(); say(t); check("Hands" not in t, "hands were found")
        head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
        top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
        for name, x in (("Hour hand", 135), ("Minute hand", 331)):
            sh("shell", "input", "tap", str(int(54 + x * 972 / 466)), str(int(top + 187 * 972 / 466))); time.sleep(2); shot(name.replace(" ", "-"))
            t = texts(); check(name in t and any(x.startswith("Size ") for x in t), name + " is cut out")
        sh("shell", "input", "tap", str(int(54 + 293 * 972 / 466)), str(int(top + 211 * 972 / 466))); time.sleep(2); check("Progress bar" not in texts(), "the sleeve is no progress bar")
        for part, x in (("Hour hand", 135), ("Minute hand", 331)):
            sh("shell", "input", "tap", str(int(54 + x * 972 / 466)), str(int(top + 187 * 972 / 466))); time.sleep(1); tap("Delete")
        shot("no-hands"); check("Hands" in texts(), "both hands are deleted")
        for part, flip in (("minute hand", 0), ("hour hand", 1)):
            tap("Select " + part); time.sleep(4)
            head = [n for n in re.findall(r"<node[^>]*>", dump()) if "Tap the hand" in n][0]
            edge = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
            def touch(x, y): sh("shell", "input", "tap", str(int(54 + (466 - x if flip else x) * 972 / 466)), str(int(edge + y * 972 / 466))); time.sleep(2)
            touch(331, 187); shot("tapped-" + part[:4])
            if not flip:
                m = [n for n in re.findall(r"<node[^>]*>", dump()) if 'text="Tolerance ' in n][0]
                y = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', m).group(1)) + 75
                sh("shell", "input", "swipe", "340", str(y), "800", str(y), "600"); time.sleep(2); shot("tolerance"); check("Tolerance 32" not in texts(), "the slider sets the tolerance")
                sh("shell", "input", "swipe", "800", str(y), "340", str(y), "600"); time.sleep(2)
                tap("Undo"); shot("undone"); twist(540, edge + 480, 150, 45, 0, 2.0)
                sh("shell", "input", "swipe", "800", str(edge + 400), "400", str(edge + 500), "500"); time.sleep(1); shot("zoomed-moved"); check("Undo" in texts(), "dragging moves the picture"); twist(540, edge + 480, 400, 45, 0, 0.2)
                touch(290, 221); shot("tapped-arm"); tap("Remove"); touch(290, 221); shot("removed-arm"); tap("Add"); touch(352, 162); shot("tapped-again")
            tap("Use as " + part); time.sleep(3); shot("used-" + part[:4]); t = texts(); check(part.capitalize() in t and any(x.startswith("Arm ") for x in t), "selected " + part + " is cut out")
        up(); up(); up()
        tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); shot("install")
        crash = sh("logcat", "-d", "-b", "crash").decode("utf8", "replace"); check(P not in crash, "no crash logged"); say("ALL PASSED"); sys.exit(0)
    if not find("Build watch face"): sh("shell", "input", "swipe", "540", "1800", "540", "700", "400"); time.sleep(2)  # so that the chips under Add show
    t = texts(); check("Digital time" not in t, "the clock was found, so it is not offered under Add")
    if PART != "make": check("Hands" in t, "no hands were invented on a digital face")
    if PART == "sports":
        t = texts(); say(t)
        for part in ("Digital time", "Battery", "Steps", "Weekday", "Month", "Day of month", "AM or PM", "Kilometers", "Miles", "Sunset", "Second time zone"): say("PASS" if part not in t or part == "Battery" else "FAIL", part + " was found")
        for _ in range(3): sh("shell", "input", "swipe", "25", "700", "25", "1900", "300")  # beside the picture, so nothing is dragged
        time.sleep(3)
        head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
        top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
        def touch(x, y): sh("shell", "input", "tap", str(int(54 + x * 972 / 466)), str(int(top + y * 972 / 466))); time.sleep(2)
        shot("zero-on"); check("Leading zero" in texts(), "the leading zero switch shows before anything is selected")
        tap("Leading zero"); time.sleep(4); shot("zero-off")
        tap("Preview"); check(wait("Fast forward", 60), "preview opens without a zero"); time.sleep(2); shot("preview-zero-off"); back()
        touch(233, 395); shot("battery-dots"); check("Progress bar" in texts(), "the dots are a progress bar")
        touch(354, 127); shot("second-time"); check("Second time zone" in texts() and "London" in texts(), "the second time is that of London")
        touch(120, 240); shot("clock"); check("Digital time" in texts(), "the clock is selected")
        tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("preview"); back()
    tap("Build watch face")
    check(wait("Install over Bluetooth", 90), "watch face builds"); shot("install")
    if PART == "panel":  # what the watch gets
        tap("Save and open Zepp"); time.sleep(2)
        sh("shell", "am", "start", "-n", f"{P}/.MainActivity"); time.sleep(2)
    if PART != "make": say("ALL PASSED"); sys.exit(0)
    tap("Install over Bluetooth"); tap("Allow"); time.sleep(3); shot("bluetooth")
    check(any("found" in t or "Turn on Bluetooth" in t for t in texts()), "explains that no watch is connected")
    up(); up(); up(); settings(); tap("Light"); shot("settings-from-install"); tap("Back")
    check("Made by you" in texts(), "returns to Install")
    def qr():
        names = sorted(sh("shell", "ls", "/sdcard/Pictures/AmazWatch").decode().split())
        say("gallery", names)
        sh("pull", "/sdcard/Pictures/AmazWatch/" + names[-1], "qr.png")
        return subprocess.run(["zbarimg", "-q", "--raw", "qr.png"], capture_output=True, text=True).stdout.strip(), len(names)
    tap("Save and open Zepp"); shot("saved")
    link, _ = qr(); say(link)
    check(link.startswith("zpkd1://127.0.0.1:"), "QR code holds the local link")
    sh("shell", "input", "keyevent", "3"); time.sleep(75)
    port, path = re.match(r"zpkd1://127.0.0.1:(\d+)(/.*)", link).groups()
    sh("forward", "tcp:9000", "tcp:" + port)
    r = subprocess.run(["curl", "-sS", "-o", "local.zpk", "-w", "%{http_code}", "http://127.0.0.1:9000" + path + "?x=1"], capture_output=True, text=True); say(r.stdout, r.stderr)
    check(r.stdout == "200" and subprocess.run(["unzip", "-tq", "local.zpk"]).returncode == 0, "face downloads while the app is in the background")
    sh("shell", "am", "start", "-n", f"{P}/.MainActivity"); time.sleep(2); sh("shell", "input", "swipe", "540", "1800", "540", "1000", "400"); time.sleep(1); shot("after-download")
    check(any("Zepp has the face" in t for t in texts()), "app reports the download")
    tap("Use online link")
    ok = False
    for _ in range(40):
        t = texts()
        if any("Online link ready" in x for x in t): ok = True; break
        if any("file host" in x for x in t): break
        time.sleep(1)
    shot("online"); say("ONLINE", ok, texts())
    if ok:
        for _ in range(4): sh("shell", "input", "swipe", "540", "900", "540", "1800", "200")
        tap("Save and open Zepp"); link, count = qr(); say(link)
        check(count == 1, "older QR code was replaced")
        r = subprocess.run(["curl", "-sSL", "-o", "online.zpk", "-w", "%{http_code}", link.replace("zpkd1://", "https://")], capture_output=True, text=True); say(r.stdout, r.stderr)
        check(open("online.zpk", "rb").read() == open("local.zpk", "rb").read(), "online link returns the same face")
    check(ok, "online link is made")
    tap("Remove from My Faces"); tap("Add to My Faces"); tap("More options"); shot("other")
    for _ in range(3): back()
    tap("My Faces"); shot("made-item"); check("Made by you" in texts(), "made face is in My Faces after Zepp fetched it")
    sh("shell", "am", "force-stop", P); sh("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity"); wait("My Faces"); time.sleep(4); tap("My Faces"); time.sleep(1)
    name = [t for t in texts() if t.startswith("Edit ")][0]; tap(name); check(wait("Edit parts"), "made face opens in the editor"); time.sleep(2); shot("made-edit")
    tap("Build watch face"); check(wait("Install over Bluetooth", 90), "made face builds again"); shot("made-rebuilt")
def art():
    """The user's own images: a dial, two hands, a small GIF with see-through parts and a wide GIF scene."""
    import math
    from PIL import Image, ImageDraw, ImageFont
    F = lambda n: ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", n)
    dial = Image.new("RGB", (900, 900), (24, 60, 70)); d = ImageDraw.Draw(dial)
    for i in range(1, 13): a = math.radians(i * 30); d.text((450 + 370 * math.sin(a), 450 - 370 * math.cos(a)), str(i), font=F(70), fill=(250, 240, 215), anchor="mm")
    dial.save("dial.png")
    hour = Image.new("RGB", (200, 600), "white"); d = ImageDraw.Draw(hour); d.polygon([(100, 20), (150, 200), (120, 580), (80, 580), (50, 200)], fill=(210, 40, 40)); hour.save("hour.jpg", quality=92)
    minute = Image.new("RGBA", (800, 120), (0, 0, 0, 0)); d = ImageDraw.Draw(minute); d.polygon([(790, 60), (600, 10), (20, 45), (20, 75), (600, 110)], fill=(250, 200, 60, 255)); minute.save("minute.png")
    balls = []
    for i in range(12):
        im = Image.new("RGBA", (240, 240), (0, 0, 0, 0)); d = ImageDraw.Draw(im); a = i * math.pi / 6; x, y = 120 + 70 * math.sin(a), 120 - 70 * math.cos(a)
        d.ellipse([20, 20, 220, 220], outline=(90, 220, 130, 255), width=12); d.ellipse([x - 34, y - 34, x + 34, y + 34], fill=(230, 90, 230, 255)); balls.append(im)
    balls[0].save("ball.gif", save_all=True, append_images=balls[1:], duration=100, loop=0, disposal=2)
    scene = []
    for i in range(24):
        im = Image.new("RGB", (640, 480), (30, 40, 90)); d = ImageDraw.Draw(im)
        for y in range(300, 480): d.line([0, y, 640, y], fill=(20, 90 + (y - 300) // 3, 60))
        d.ellipse([110 + i * 15, 250 - int(110 * abs(math.sin(i * math.pi / 12))), 190 + i * 15, 330 - int(110 * abs(math.sin(i * math.pi / 12)))], fill=(250, 150, 40)); scene.append(im)
    scene[0].save("scene.gif", save_all=True, append_images=scene[1:], duration=80, loop=0)
    files = ["scene.gif", "ball.gif", "minute.png", "hour.jpg", "dial.png"]  # the picker shows the newest first
    for i, f in enumerate(files[::-1]):
        sh("push", f, "/sdcard/Pictures/" + f); sh("shell", "touch", "-t", "2026122%d1200" % (5 - i), "/sdcard/Pictures/" + f)
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    return files[::-1]
def choose(files, name):
    time.sleep(3); m = [n for n in re.findall(r"<node[^>]*>", dump()) if re.search(r'content-desc="(Photo|Media|Screenshot|GIF|Image)[^"]* (on|taken)', n)]
    say("picker", [re.search(r'content-desc="([^"]*)"', n).group(1) for n in m])
    x = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', m[files.index(name)]).groups()))
    sh("shell", "input", "tap", str((x[0] + x[2]) // 2), str((x[1] + x[3]) // 2)); time.sleep(4)
def moving(what):
    from PIL import Image, ImageChops; import io
    a, b = [Image.open(io.BytesIO(sh("exec-out", "screencap", "-p"))).convert("RGB").crop((0, 300, 1080, 1500)) for _ in range(2)]
    check(ImageChops.difference(a, b).getbbox() is not None, what)
def package(tag):
    """Fetches the face through the local link in the QR code."""
    import zipfile, io
    for _ in range(6):
        open("q.png", "wb").write(sh("exec-out", "screencap", "-p"))
        link = subprocess.run(["zbarimg", "-q", "--raw", "q.png"], capture_output=True, text=True).stdout.strip()
        if link: break
        sh("shell", "input", "swipe", "540", "1700", "540", "1100", "300"); time.sleep(1)
    port, path = re.match(r"zpkd1://127.0.0.1:(\d+)(/.*)", link).groups(); sh("forward", "tcp:9000", "tcp:" + port)
    data = subprocess.run(["curl", "-sS", "http://127.0.0.1:9000" + path], capture_output=True).stdout; open(f"shots/{tag}.zpk", "wb").write(data)
    z = zipfile.ZipFile(io.BytesIO(zipfile.ZipFile(io.BytesIO(data)).read("device.zip"))); say(tag, len(data), [n for n in z.namelist() if "assets" in n])
    return z.namelist(), z.read("watchface/index.js").decode()
def top_of_page():
    for _ in range(4): sh("shell", "input", "swipe", "15", "900", "15", "1900", "200")  # beside the picture, which takes drags itself
    time.sleep(1)
def layers(): return [t for t in texts() if t.startswith("Move ") and t.endswith(" up")]
def add(label):
    """Taps a chip under "Add hand image" or "Add image"; the panel above them can have the same words."""
    for i in range(8):
        nodes = re.findall(r"<node[^>]*>", dump()); at = [k for k, n in enumerate(nodes) if 'text="Add hand image"' in n]
        for node in nodes[at[0]:] if at else []:
            b = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups()))
            if f'text="{label}"' in node and b[3] > b[1] and b[3] < 2250: sh("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(2); say("added", label); return
        sh("shell", "input", "swipe", "15", "1800", "15", "1200", "400"); time.sleep(1)
    shot("missing"); say("FAIL: not found", label, texts()); sys.exit(1)
def title(): t = texts(); return t[t.index("Use as") - 3:t.index("Use as")] if "Use as" in t else []
if PART == "hands":
    files = art(); tap("Create"); tap("Start empty"); time.sleep(2); shot("empty"); check("Add hand image" in texts(), "hand images have their own place")
    add("Background"); choose(files, "dial.png"); tap("Use as background"); time.sleep(3)
    add("Image or GIF"); choose(files, "hour.jpg"); shot("image"); check("Image 1" in texts() and "Use as" in texts(), "an image can be used as a hand")
    tap("Hour hand"); time.sleep(4); shot("image-to-hour"); check("Hour hand" in title(), "image became the hour hand")
    tap("Layers"); time.sleep(1); check(layers() == ["Move Hour hand up"], "the image itself is gone"); back()
    tap("Minute hand"); time.sleep(3); shot("hour-to-minute"); check("Minute hand" in title(), "picture moved to the minute hand")
    top_of_page(); tap("Layers"); time.sleep(1); check(layers() == ["Move Minute hand up"], "only the minute hand is left"); back()
    top_of_page(); tap("Image"); time.sleep(3); shot("hand-to-image"); check("Image 1" in texts(), "hand became an image again")
    tap("Minute hand"); time.sleep(4); top_of_page()
    add("Hour hand"); choose(files, "minute.png"); shot("both"); check("Hour hand" in title(), "hand image is added directly"); top_of_page()
    tap("Minute hand"); time.sleep(3); shot("swapped"); tap("Layers"); time.sleep(1); check(len(layers()) == 2, "both hands are still there after a swap"); back()
    top_of_page(); add("Image or GIF"); choose(files, "ball.gif"); shot("gif"); tap("Second hand"); time.sleep(5); shot("gif-to-second"); check("Second hand" in title(), "a GIF can be a hand")
    for _ in range(5): sh("shell", "input", "swipe", "15", "1900", "15", "900", "300")
    time.sleep(1); shot("editor-end"); tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(1); shot("install")
    names, script = package("hands"); check(all(f"assets/hand_{h}.png" in names for h in ("hour", "minute", "second")), "face holds all three hands"); check("IMG_ANIM" not in script, "no image is left behind")
if PART == "zero":
    files = art(); tap("Create"); tap("Start empty"); time.sleep(2); tap("Digital time"); time.sleep(3); top_of_page(); shot("with-zero"); check("Leading zero" in texts(), "the time has a leading zero switch")
    tap("Leading zero"); time.sleep(3); top_of_page(); shot("without-zero")
    for _ in range(4): sh("shell", "input", "swipe", "15", "1900", "15", "900", "300")
    tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(1); shot("install")
    names, script = package("zero"); check(script.count("hour_zero: 0") == 2 and "hour_zero: 1" not in script and "align.RIGHT" in script, "the watch leaves the zero out")
    top_of_page(); [down() for _ in range(3)]
    tap("Remove from My Faces" if find("Remove from My Faces") else "Add to My Faces"); time.sleep(1)
    if "Add to My Faces" in texts(): tap("Add to My Faces")
    sh("shell", "am", "force-stop", P); start(); tap("My Faces"); time.sleep(1); tap("Edit My face"); check(wait("Edit parts", 60), "face opens again"); time.sleep(4); shot("reopened")
    head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]; top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
    sh("shell", "input", "tap", "540", str(top + 470)); time.sleep(2); shot("reopened-time")
    check(re.search(r'checked="false"', [n for n in re.findall(r"<node[^>]*>", dump()) if 'checkable="true"' in n][0]) is not None, "the zero stays off after reopening")
if PART == "layers":
    files = art(); tap("Create"); shot("create"); tap("Start empty"); time.sleep(2); shot("empty"); check("Edit parts" in texts(), "starts without a screenshot")
    add("Background"); choose(files, "dial.png"); shot("fit-background"); tap("Use as background"); time.sleep(3); shot("background")
    add("Hour hand"); choose(files, "hour.jpg"); shot("hour"); down(); down(); shot("hour-end"); check("Remove background" in texts(), "a photo of a hand can lose its background"); top_of_page()
    add("Minute hand"); choose(files, "minute.png"); shot("minute"); down(); down(); check("Turn 90°" in texts(), "a hand can be turned"); top_of_page()
    add("Image or GIF"); choose(files, "ball.gif"); shot("gif"); check(any(t == "GIF 1" for t in texts()), "GIF is added"); moving("GIF moves in the editor")
    tap("Layers"); time.sleep(1); shot("layers"); check(layers()[0] == "Move GIF 1 up", "GIF is on top")
    tap("Move GIF 1 down"); tap("Move GIF 1 down"); time.sleep(1); shot("layers-moved"); check(layers()[-1] == "Move GIF 1 up", "GIF is under both hands"); back()
    top_of_page(); head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
    top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
    sh("shell", "input", "swipe", "540", str(top + 330), "540", str(top + 580), "600"); time.sleep(1); shot("gif-dragged")
    for _ in range(3): sh("shell", "input", "swipe", "540", "1900", "540", "900", "300")
    shot("editor-end"); tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(1); shot("install"); moving("preview moves")
    names, script = package("layers"); check("assets/anim/image1_11.png" in names and "assets/hand_hour.png" in names, "face holds the GIF and the hands")
    check(0 < script.index("IMG_ANIM") < script.index("hand_hour.png") < script.index("hand_minute.png"), "layers keep their order on the watch")
    top_of_page(); [down() for _ in range(3)]
    tap("Remove from My Faces" if find("Remove from My Faces") else "Add to My Faces"); time.sleep(1)
    if "Add to My Faces" in texts(): tap("Add to My Faces")
    sh("shell", "am", "force-stop", P); start(); tap("My Faces"); time.sleep(1); tap("Edit My face"); check(wait("Edit parts", 60), "face opens again"); time.sleep(4); shot("reopened"); moving("GIF still moves")
    tap("Layers"); time.sleep(1); check(layers()[-1] == "Move GIF 1 up", "layer order is kept"); shot("reopened-layers")
if PART == "gif":
    files = art(); tap("Create"); tap("Choose image or GIF"); choose(files, "scene.gif"); check(wait("Detect parts"), "GIF opens in crop"); shot("crop"); moving("GIF moves while cropping")
    tap("Detect parts"); check(wait("Digital time", 90), "editor opens")
    for _ in range(30):  # finding parts can take longer on a slow emulator
        if not any(t.startswith(("Detecting", "Matching")) for t in texts()): break
        time.sleep(3)
    shot("edit"); check("Digital time" in texts(), "time is added"); moving("background moves in the editor")
    tap("Layers"); time.sleep(1); shot("layers"); back(); top_of_page()
    tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(1); shot("install"); moving("preview moves")
    names, script = package("gif"); check(sum("assets/anim/bg_" in n for n in names) >= 20 and "IMG_ANIM" in script, "face holds the animation")
def canvas_shots(name, gaps):
    """Screenshots only, close together; reading the page in between would take seconds."""
    global n
    out = []
    for g in gaps:
        time.sleep(g); n += 1; f = f"shots/{n:02d}-{name}.png"; open(f, "wb").write(sh("exec-out", "screencap", "-p")); out.append(f)
    say(name, out); return out
def differ(files):
    from PIL import Image, ImageChops
    a, b = [Image.open(f).convert("RGB").crop((0, 300, 1080, 2100)) for f in files[-2:]]
    return ImageChops.difference(a, b).getbbox() is not None
def set_clock():
    sh("root"); time.sleep(5); sh("wait-for-device"); sh("shell", "settings", "put", "global", "auto_time", "0"); sh("shell", "setprop", "persist.sys.timezone", "GMT"); sh("shell", "date", "010315072027.00"); say(sh("shell", "date"))
def try_preview(tag):
    check(differ(canvas_shots(tag + "-now", (0, 2.2))), "the clock runs")
    tap("Fast forward"); check("Stop" in texts(), "fast forward can be stopped"); check(differ(canvas_shots(tag + "-fast", (0, 0.5, 0.5, 0.5))), "the hands race")
    tap("Stop"); shot(tag + "-stopped"); check("Fast forward" in texts(), "back at the current time")
def add_value(label):
    """The chips for values run off the right edge."""
    for _ in range(12):
        p = find("Add")
        if p and p[1] < 1900: break
        sh("shell", "input", "swipe", "15", "1800", "15", "1200", "400"); time.sleep(1)
    row = p[1] + 133  # the chips under that title
    for _ in range(6):
        q = find(label)
        if q and abs(q[1] - row) < 60 and q[0] < 1000: sh("shell", "input", "tap", str(q[0]), str(q[1])); time.sleep(3); say("added", label); return
        sh("shell", "input", "swipe", "900", str(row), "400", str(row), "400"); time.sleep(1)
    shot("missing"); say("FAIL: not found", label, texts()); sys.exit(1)
def to_build():
    for _ in range(6): sh("shell", "input", "swipe", "15", "1900", "15", "900", "300")
    tap("Build watch face"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(2)
if PART == "live":
    files = art(); set_clock(); sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Start empty"); time.sleep(2)
    add("Background"); choose(files, "dial.png"); tap("Use as background"); time.sleep(3)
    add("Hour hand"); choose(files, "hour.jpg"); top_of_page(); add("Minute hand"); choose(files, "minute.png"); top_of_page()
    add("Image or GIF"); choose(files, "ball.gif"); top_of_page();
    for label in ("Digital time", "Day of month", "Weekday"): add_value(label); top_of_page()
    shot("editor"); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); try_preview("sheet")
    back(); check("Edit parts" in texts() and "Fast forward" not in texts(), "preview closes and the editor stays"); shot("closed")
    to_build(); shot("install"); try_preview("install")
    for _ in range(3): down()
    tap("Remove from My Faces" if find("Remove from My Faces") else "Add to My Faces"); time.sleep(1)
    if "Add to My Faces" in texts(): tap("Add to My Faces")
    sh("shell", "am", "force-stop", P); start(); tap("My Faces"); check(wait("Fast forward", 60), "a saved face runs too"); time.sleep(1); try_preview("item")
    back(); tap("Gallery"); time.sleep(4); first = [t for t in texts() if t in known][0]; tap(first); check(wait("Install over Bluetooth", 60), "gallery face opens"); shot("gallery-face"); check("Fast forward" not in texts(), "a gallery face stays a picture")
if PART == "livepanel":
    set_clock(); panel_face("panel.png"); sh("push", "panel.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose(["face.png"], "face.png"); check(wait("Detect parts"), "opens in crop"); tap("Detect parts"); wait("Edit parts", 90)
    for _ in range(90):
        if not {"Detecting parts", "Matching fonts"} & set(texts()): break
        time.sleep(1)
    shot("editor"); tap("Hands"); time.sleep(1); top_of_page(); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); try_preview("sheet")
    back(); to_build(); shot("install"); try_preview("install")
if PART in ("arms", "flip"):
    from PIL import Image, ImageDraw
    files = art(); S = 2
    def arm(name, side):
        """A bent black sleeve with a white glove, leaning as in a drawing."""
        im = Image.new("RGBA", (300 * S, 240 * S), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
        q = [((1-t)**2*30 + 2*t*(1-t)*110 + t*t*165, (1-t)**2*205 + 2*t*(1-t)*205 + t*t*135) for t in [i / 40 for i in range(41)]]
        for x, y in q: d.ellipse([(x - 13) * S, (y - 13) * S, (x + 13) * S, (y + 13) * S], fill="black")
        for g, f in ((5, "black"), (0, "white")):
            d.ellipse([(180 - 38 - g) * S, (105 - 38 - g) * S, (180 + 38 + g) * S, (105 + 38 + g) * S], fill=f); d.line([190 * S, 90 * S, 265 * S, 40 * S], fill=f, width=(22 + 2 * g) * S)
            d.ellipse([(265 - 11 - g) * S, (40 - 11 - g) * S, (265 + 11 + g) * S, (40 + 11 + g) * S], fill=f)
        (im if side > 0 else im.transpose(Image.FLIP_LEFT_RIGHT)).save(name)
    arm("right.png", 1); arm("left.png", -1); frames = []
    for i in range(4):  # an armless figure that taps its foot
        im = Image.new("RGBA", (900, 900), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
        for x in (400, 470): d.rectangle([x, 600, x + 40, 690], fill="black")
        d.ellipse([310, 670, 445, 730], fill=(240, 220, 60, 255)); d.ellipse([465, 670 - 12 * i, 600, 730 - 12 * i], fill=(240, 220, 60, 255))
        d.ellipse([360, 490, 560, 640], fill=(200, 30, 40, 255)); d.rectangle([395, 400, 510, 520], fill="black"); d.ellipse([320, 190, 580, 420], fill=(250, 240, 220, 255), outline="black", width=6)
        for x in (400, 470): d.ellipse([x, 260, x + 30, 320], fill="black")
        if PART == "flip": d.ellipse([540, 315, 640, 365], fill="black")  # a nose, to see which way it faces
        frames.append(im)
    frames[0].save("figure.gif", save_all=True, append_images=frames[1:], duration=150, loop=0, disposal=2)
    names = ["left.png", "right.png", "figure.gif"]
    for i, f in enumerate(names): sh("push", f, "/sdcard/Pictures/" + f); sh("shell", "touch", "-t", "2026122%d1200" % (8 - i), "/sdcard/Pictures/" + f)
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3); files = names + files
    set_clock(); sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Start empty"); time.sleep(2)
    add("Background"); choose(files, "dial.png"); tap("Use as background"); time.sleep(3)
    add("Image or GIF"); choose(files, "figure.gif"); tap("Fill screen"); time.sleep(2); top_of_page()
    add("Hour hand"); choose(files, "left.png"); shot("hour"); down(); check("Behind the head" in texts(), "the hour arm can go behind the head"); shot("hour-panel"); down(); check("Turn around" in texts() and "Turning point 100%" in texts(), "an arm turns on its end"); top_of_page()
    add("Minute hand"); choose(files, "right.png"); shot("minute"); check("Behind the head" not in texts(), "the minute arm stays in front"); top_of_page()
    tap("Layers"); time.sleep(1); tap("Move GIF 1 down"); tap("Move GIF 1 down"); time.sleep(1); check(layers()[-1] == "Move GIF 1 up", "the figure is under both arms"); back(); time.sleep(2); shot("editor")
    if PART == "flip":
        def switches():
            """The flip switches: on, off, or missing."""
            out = {}; nodes = re.findall(r"<node[^>]*>", dump())
            for name in ("Flip from 12:00 to 6:00", "Flip background"):
                for i, node in enumerate(nodes):
                    if f'text="{name}"' in node:
                        out[name] = next(('checked="true"' in m for m in nodes[i::-1] if 'checkable="true"' in m), None); break
            say("switches", out); return out
        def to_switch(label="Flip from 12:00 to 6:00"):
            for _ in range(10):
                p = find(label)
                if p and p[1] < 2000: return
                sh("shell", "input", "swipe", "15", "1700", "15", "1200", "400"); time.sleep(1)
        def at(clock, tag):
            sh("shell", "date", "0103" + clock[:4] + "2027." + (clock[4:] or "00")); top_of_page(); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(1); shot(tag); back(); time.sleep(1)
        to_switch(); shot("switch-off"); check(switches() == {"Flip from 12:00 to 6:00": False}, "off to begin with")
        at("1420", "off-1420")
        to_switch(); tap("Flip from 12:00 to 6:00"); time.sleep(1); to_switch("Flip background"); shot("switch-on"); check(switches() == {"Flip from 12:00 to 6:00": True, "Flip background": False}, "the background stays by itself")
        for clock in ("1420", "0220", "1020", "2220"): at(clock, "on-" + clock)
        sh("shell", "date", "010317592027.40"); top_of_page(); tap("Preview"); wait("Fast forward", 60); shot("before-six"); time.sleep(20); shot("after-six")
        tap("Fast forward"); canvas_shots("fast", (0, 3, 3, 3, 3)); tap("Stop"); back()
        to_switch("Flip background"); tap("Flip background"); at("1420", "background-1420"); to_switch("Flip background"); tap("Flip background")
        sh("shell", "date", "010314202027.00"); to_build(); shot("install")
        names, script = package("flip"); check({"assets/hand_hour_flipped.png", "assets/hand_minute_flipped.png", "assets/head_flipped.png", "assets/anim/image1_flipped_3.png"} <= set(names) and "assets/bg_flipped.png" not in names, "the watch gets both sides")
        check("today.hour % 12 < 6" in script and "MINUTEEND, flip" in script, "the watch turns them over by itself")
        top_of_page(); [down() for _ in range(3)]
        tap("Remove from My Faces" if find("Remove from My Faces") else "Add to My Faces"); time.sleep(1)
        if "Add to My Faces" in texts(): tap("Add to My Faces")
        sh("shell", "am", "force-stop", P); start(); tap("My Faces"); time.sleep(2); tap("Duplicate My face"); time.sleep(3); tap("Edit My face copy"); check(wait("Edit parts", 60), "a copy opens"); time.sleep(4); to_switch("Flip background"); shot("copy")
        check(switches() == {"Flip from 12:00 to 6:00": True, "Flip background": False}, "a copy keeps the choice")
        crash = sh("logcat", "-d", "-b", "crash").decode("utf8", "replace"); check(P not in crash, "no crash logged"); say("ALL PASSED"); sys.exit(0)
    from PIL import ImageStat
    for clock in ("0008", "1220", "1000", "0645"):
        sh("shell", "date", "0103" + clock + "2027.00"); top_of_page(); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("at-" + clock); back()
    tap("Preview"); time.sleep(2); try_preview("sheet"); back(); to_build(); shot("install")
    names, script = package("arms"); order = [script.index(x) for x in ("anim_prefix: 'image1'", "hand_hour.png", "head.png", "hand_minute.png")]; check(order == sorted(order) and "assets/head.png" in names, "the watch gets the same order")
if PART in ("touch", "cycle", "any"):
    (label_face if PART == "touch" else panel_face)("label.png"); sh("push", "label.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose(["face.png"], "face.png"); check(wait("Detect parts"), "opens in crop"); tap("Detect parts"); edited("editor opens")
    def place(x, y):
        head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
        top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
        return str(int(54 + x * 972 / 466)), str(int(top + y * 972 / 466))
    def touch(x, y): sh("shell", "input", "tap", *place(x, y)); time.sleep(2)
    def drag(x, y, to_x, to_y): sh("shell", "input", "swipe", *place(x, y), *place(to_x, to_y), "1200"); time.sleep(2)
    def box(): return list(map(int, re.search(r"x (\d+), y (\d+), (\d+) × (\d+)", " ".join(texts())).groups()))
    def chip(title, label):
        for _ in range(12):
            p = find(title)
            if p and p[1] < 1900: break
            sh("shell", "input", "swipe", "15", "1800", "15", "1300", "400"); time.sleep(1)
        row = p[1] + 133
        for _ in range(24):
            q = find(label)
            if q and q[0] < 1000 and abs(q[1] - row) < 60: sh("shell", "input", "tap", str(q[0]), str(q[1])); time.sleep(3); say("chose", label); return
            sh("shell", "input", "swipe", "900", str(row), "400", str(row), "400"); time.sleep(1)
        shot("missing"); check(False, label + " can be chosen")
    if PART == "any":
        def has(*words): t = texts(); return all(w in t for w in words)
        def write(old, new):
            for _ in range(6):
                f = [n for n in re.findall(r"<node[^>]*>", dump()) if "EditText" in n and f'text="{old}"' in n]
                if f: break
                sh("shell", "input", "swipe", "15", "1700", "15", "1300", "400"); time.sleep(1)
            b = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', f[0]).groups()))
            sh("shell", "input", "tap", str(b[2] - 40), str((b[1] + b[3]) // 2)); time.sleep(2)
            for _ in old: sh("shell", "input", "keyevent", "67")
            sh("shell", "input", "text", new.replace(" ", "%s")); time.sleep(2); shot("typing"); back()
        chip("Add", "Text"); top_of_page(); time.sleep(2); shot("text"); down(); write("Text", "Good day!"); top_of_page(); shot("text-written"); check(has("Good day!"), "free text is on the face")
        chip("Add tap action", "Cycle values"); top_of_page(); time.sleep(3); shot("cycle")
        chip("Add new", "Date"); shot("date-panel"); check(has("4. Date"), "a date can be added"); top_of_page(); shot("date")
        chip("Add new", "Text"); shot("text-panel"); check(has("5. Text"), "free text can be added"); write("Text", "Hello Mark"); check(has("5. Hello Mark"), "it has its own words"); top_of_page(); shot("text-in-cycle")
        chip("Add from face", "Good day!"); check(has("6. Good day!"), "text from the face"); top_of_page()
        chip("Add from face", "Digital time"); check(has("7. Digital time"), "the clock too"); top_of_page(); shot("clock-in-cycle")
        area = box(); say("area", area); tap("Try it in Preview"); check(wait("Tap an outlined area", 60), "preview opens"); time.sleep(1)
        b = [list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())) for n in re.findall(r"<node[^>]*>", dump()) if '"Preview of the watch face"' in n][0]; w = (b[2] - b[0]) / 466
        shot("preview"); order = ["Battery", "Steps", "Temperature", "Date", "Hello Mark", "Good day!", "Digital time"]
        seen = []
        for i in range(8):
            sh("shell", "input", "tap", str(int(b[0] + (area[0] + area[2] / 2) * w)), str(int(b[1] + (area[1] + area[3] / 2) * w))); time.sleep(2); t = [x for x in texts() if x.startswith("Shows ")]; seen += t; shot(f"tap{i}")
        say("seen", seen); check(len(seen) == 8 and {x[6:] for x in seen} == set(order), "every part takes its turn"); back()
        to_build(); shot("install"); names, script = package("any"); check("'date', 'text_2', 'text_1', 'time'" in script and "assets/text_2_word_0.png" in names, "the watch gets them all")
        time.sleep(10); sh("shell", "am", "force-stop", P); start(); tap("My Faces"); check(wait("Edit My face", 60), "it is in My Faces"); tap("Edit My face"); check(wait("Edit parts", 60), "opens again"); time.sleep(4); shot("reopened")
        touch(area[0] + area[2] / 2, area[1] + area[3] / 2); shot("reopened-cycle"); down(); check(has("4. Date", "5. Hello Mark"), "the words are kept"); shot("reopened-panel")
        check(P not in sh("logcat", "-d", "-b", "crash").decode("utf8", "replace"), "no crash logged"); say("ALL PASSED"); sys.exit(0)
    if PART == "cycle":
        from PIL import Image, ImageChops
        def bounds(label): return [list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())) for n in re.findall(r"<node[^>]*>", dump()) if f'"{label}"' in n][0]
        def picture(b, x0, y0, x1, y1):
            import io
            w = (b[2] - b[0]) / 466
            return Image.open(io.BytesIO(sh("exec-out", "screencap", "-p"))).convert("L").crop((int(b[0] + x0 * w), int(b[1] + y0 * w), int(b[0] + x1 * w), int(b[1] + y1 * w)))
        def has(*words): t = texts(); return all(w in t for w in words)
        shot("start"); chip("Add tap action", "Cycle values"); top_of_page(); time.sleep(3); shot("cycle"); check(has("Tap to cycle", "Try it in Preview", "1. Battery", "2. Steps"), "a list of values")
        on_value = box(); say("area", on_value); check(on_value[0] < 180 < on_value[0] + 90 and on_value[1] < 301 < on_value[1] + 90, "the area lies on the value")
        tap("2. Steps"); shot("steps"); down(); down(); shot("panel"); check(has("3. Temperature", "Tapping Steps opens", "Nothing", "Same place"), "the rest of the panel")
        tap("Activity"); time.sleep(1); shot("opens"); top_of_page(); shot("with-app"); area = box(); say("area", area); check(area != on_value, "the area makes room for the app")
        tap("Try it in Preview"); check(wait("Tap an outlined area", 60), "preview tells what to do"); time.sleep(1); b = bounds("Preview of the watch face"); w = (b[2] - b[0]) / 466; shot("preview"); shots = [picture(b, 162, 286, 222, 312)]
        def press(x, y): sh("shell", "input", "tap", str(int(b[0] + x * w)), str(int(b[1] + y * w))); time.sleep(2)
        for value in ("Steps", "Temperature", "Battery"):
            press(area[0] + 45, area[1] + 45); shot("shows-" + value.lower()); check(has("Shows " + value), "a tap shows " + value)
            if value == "Steps": press(192, 301); shot("opens-activity"); check(has("Opens Activity"), "the steps open their app")
        tap("Tap areas"); time.sleep(1); shot("without-areas"); press(area[0] + 45, area[1] + 45); check(has("Shows Steps"), "taps work without outlines too"); back()
        down(); tap("Same place"); time.sleep(3); top_of_page(); shot("apart"); down(); tap("Same place"); time.sleep(3)
        tap("Heart rate"); time.sleep(3); top_of_page(); down(); shot("four"); check(has("4. Heart rate"), "a value can be added"); tap("Remove Heart rate"); time.sleep(2); check(not has("4. Heart rate"), "and removed"); shot("three")
        tap("Move Temperature up"); time.sleep(1); shot("moved-up"); check(has("2. Temperature", "3. Steps"), "the order can be changed"); top_of_page(); area = box()
        to_build(); shot("install"); names, script = package("cycle"); check("['battery', 'temperature', 'steps']" in script and "showing.steps" in script and "present()" in script, "the watch gets the cycle")
        time.sleep(6); back(); back(); check("Save changes?" not in texts(), "an installed face is saved already"); sh("shell", "am", "force-stop", P); start(); tap("My Faces"); check(wait("Edit My face", 60), "it is in My Faces"); tap("Edit My face"); check(wait("Edit parts", 60), "opens again"); time.sleep(4); shot("reopened")
        touch(area[0] + area[2] / 2, area[1] + area[3] / 2); shot("reopened-cycle"); check(has("Tap to cycle", "1. Battery", "2. Temperature"), "the cycle is kept")
        tap("Delete"); time.sleep(3); shot("deleted"); check(not has("Tap to cycle"), "it can be deleted")
        check(P not in sh("logcat", "-d", "-b", "crash").decode("utf8", "replace"), "no crash logged"); say("ALL PASSED"); sys.exit(0)
    shot("start"); touch(233, 281); check("Steps" in texts(), "steps are selected"); steps = box()
    down(); shot("add-row"); chip("Add tap action", "Open an app"); top_of_page(); shot("added"); check("Opens Activity" in texts(), "a target is added and selected")
    x, y, w, h = box(); check(abs(x + w / 2 - steps[0] - steps[2] / 2) < 3 and abs(y + h / 2 - steps[1] - steps[3] / 2) < 3 and w >= 90 and h >= 90, f"it covers the steps {steps} {box()}")
    drag(x + w - 1, y + h - 1, x + w + 40, y + h + 20); b = box(); check(b[:2] == [x, y] and 30 - 6 < b[2] - w <= 42 and 10 - 4 < b[3] - h <= 22, f"dragging the corner resizes it {b}")
    touch(233, 281); check("Steps" in texts() and "Opens Activity" not in texts(), "another tap reaches the steps under it")
    touch(233, 281); check("Opens Activity" in texts(), "and the next one the target again")
    touch(233, 30); check("Opens Activity" not in texts(), "a tap beside it selects nothing"); shot("unselected")
    chip("Add tap action", "Open an app"); top_of_page(); check("Opens Activity" in texts(), "a second target"); x, y, w, h = box()
    drag(x + w / 2, y + h / 2, 100, 100); b = box(); check(abs(b[0] + b[2] / 2 - 100) < 16 and abs(b[1] + b[3] / 2 - 100) < 16 and b[2:] == [w, h], f"dragging moves it {b}"); shot("moved")
    def pick(label):
        for _ in range(6):
            q = find(label)
            if q and q[0] < 1000: sh("shell", "input", "tap", str(q[0]), str(q[1])); time.sleep(2); return
            row = find("Flashlight"); at = str(row[1] if row else at_row); sh("shell", "input", "swipe", "900", at, "400", at, "400"); time.sleep(1)
    at_row = find("Heart rate")[1]; pick("Workout"); shot("other-app"); check("Opens Workout" in texts(), "the app can be changed")
    tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("preview"); back()
    to_build(); shot("install"); names, script = package("touch")
    check("type: hmUI.data_type.STEP" in script[script.index("widget.IMG_CLICK"):] and "url: 'SportListScreen', native: true" in script and "FlashLightScreen" not in script and "assets/target_2.png" in names, "the watch gets both targets")
    back(); time.sleep(1); back(); check("Save changes?" not in texts(), "an installed face is saved already"); sh("shell", "am", "force-stop", P); start(); tap("My Faces"); check(wait("Edit My face", 60), "it is in My Faces"); tap("Edit My face"); check(wait("Edit parts", 60), "opens again"); time.sleep(4); shot("reopened")
    touch(100, 100); check("Opens Workout" in texts() and box() == b, "the target is kept"); tap("Delete"); check("Opens Workout" not in texts(), "it can be deleted"); shot("deleted"); touch(100, 100); check("Opens Workout" not in texts(), "and is gone")
if PART == "fonts":
    def bounds(label):
        found = [n for n in re.findall(r"<node[^>]*>", dump()) if f'"{label}"' in n]
        return list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', found[0]).groups())) if found else None
    def slide(name, part):
        for _ in range(6):
            b = bounds(name)
            if b and b[1] > 300 and b[3] < 2150: break
            sh("shell", "input", "swipe", "15", "1500", "15", "1000", "400"); time.sleep(1)
        a, c = b[0] + 30, b[2] - 30; y = str((b[1] + b[3]) // 2)
        sh("shell", "input", "swipe", str(a), y, str(int(a + (c - a) * part)), y, "800"); time.sleep(3)
    shot("gallery-100"); settings(); shot("settings-100"); check("Heading size 100%" in texts() and "Text size 100%" in texts(), "both start at 100%")
    slide("Heading size", 1); shot("headings-150"); check("Heading size 150%" in texts(), "headings at 150%"); check("Text size 100%" in texts(), "text unchanged")
    slide("Text size", 1); shot("settings-150"); check("Text size 150%" in texts(), "text at 150%")
    down(); shot("settings-150-end"); check("Build number" in texts(), "the build number can be reached"); back(); time.sleep(2)
    shot("gallery-150"); first = [t for t in texts() if t in known][0]; down(); down(); shot("gallery-150-scrolled"); up(); tap("Menu"); shot("menu"); tap("Install a downloaded face"); shot("dialog"); back()
    tap("Sort and layout"); time.sleep(1); shot("sheet"); tap("3"); back(); time.sleep(3); shot("three"); tap("Search"); sh("shell", "input", "text", "echo"); time.sleep(2); shot("search"); back(); back()
    top_of_page(); first = [t for t in texts() if t in known][0]; tap(first); time.sleep(4); shot("face"); down(); down(); shot("face-end"); tap("Add to My Faces"); back(); time.sleep(1); tap("My Faces"); time.sleep(3); shot("my-faces"); tap("Remove " + first); shot("remove"); tap("Cancel"); tap("Favorites"); shot("favorites")
    panel_face("panel.png"); sh("push", "panel.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    sh("shell", "am", "force-stop", P); start(); time.sleep(5); shot("restarted"); settings(); check("Heading size 150%" in texts() and "Text size 150%" in texts(), "the sizes are remembered"); back()
    tap("Create"); shot("create"); tap("Choose image or GIF"); choose(["face.png"], "face.png"); check(wait("Detect parts"), "opens in crop"); shot("crop"); tap("Detect parts"); edited("editor opens"); shot("editor"); down(); shot("editor-end"); 
    for _ in range(3):
        if find("Cycle values"): break
        sh("shell", "input", "swipe", "15", "1500", "15", "1000", "400"); time.sleep(1)
    def low(): sh("shell", "input", "swipe", "15", "1700", "15", "900", "300"); time.sleep(2)
    tap("Cycle values"); top_of_page(); time.sleep(2); shot("cycle"); low(); shot("cycle-panel"); low(); shot("cycle-end"); top_of_page(); tap("Try it in Preview"); wait("Tap an outlined area", 60); time.sleep(2); shot("preview"); back()
    top_of_page(); tap("Layers"); time.sleep(1); shot("layers"); back(); back(); time.sleep(1); shot("save-dialog"); tap("Save"); check(wait("Edit My face", 90), "saved"); time.sleep(2); shot("saved"); tap("My face"); time.sleep(3); shot("install"); down(); shot("install-end"); back()
    settings(); slide("Text size", 0); b = bounds("Text size"); sh("shell", "input", "tap", str(b[0] + 30), str((b[1] + b[3]) // 2)); time.sleep(2); check("Text size 100%" in texts(), "text can go back to 100%"); shot("text-back")
if PART in ("fontset", "fontface"):
    import zipfile
    G = "https://raw.githubusercontent.com/google/fonts/main/ofl/"
    for f, u in (("lobster.ttf", "lobster/Lobster-Regular.ttf"), ("pacifico.ttf", "pacifico/Pacifico-Regular.ttf")): subprocess.run(["curl", "-fsSL", "-o", f, G + u], check=True)
    with zipfile.ZipFile("fontpack.zip", "w") as z: z.write("pacifico.ttf", "fonts/pacifico.ttf"); z.writestr("fonts/readme.txt", "hello")
    open("notafont.ttf", "w").write("hello" * 100); sh("shell", "mkdir", "-p", "/sdcard/Download")
    for f in ("lobster.ttf", "fontpack.zip", "notafont.ttf"): sh("push", f, "/sdcard/Download/" + f)
    def nodes(label): return [tuple(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())) for n in re.findall(r"<node[^>]*>", dump()) if f'text="{label}"' in n]
    def show(title):
        for i in range(24):
            b = nodes(title)
            if b and 300 < b[0][1] < 1800: return b[0][3]
            y = ("1700", "1100") if i % 12 < 8 else ("900", "1900")
            sh("shell", "input", "swipe", "15", y[0], "15", y[1], "400"); time.sleep(1)
        shot("missing"); say("FAIL: no section", title, texts()); sys.exit(1)
    def pick(title, label):
        y = show(title)
        for i in range(30):
            b = [n for n in nodes(label) if y < n[1] < y + 200 and n[0] < 960 and n[2] > n[0]]
            if b: sh("shell", "input", "tap", str((b[0][0] + min(b[0][2], 1060)) // 2), str((b[0][1] + b[0][3]) // 2)); time.sleep(2); say("picked", title, label); return
            x = ("900", "350") if i < 22 else ("200", "1000"); sh("shell", "input", "swipe", x[0], str(y + 90), x[1], str(y + 90), "400"); time.sleep(1)
        shot("missing"); say("FAIL: no chip", title, label, texts()); sys.exit(1)
    def file(name):
        time.sleep(4)
        if name not in texts():
            if "Download" not in texts(): tap("Show roots"); tap([t for t in texts() if t.startswith("sdk_")][-1])
            tap("Download")
        tap(name); time.sleep(4)
    def add(name): show("Your fonts"); tap("Add font file"); file(name)
if PART == "fontset":
    settings(); shot("settings"); show("Watch face fonts"); shot("settings-2"); down(); shot("settings-end")
    pick("App font", "Lora"); shot("app-lora"); pick("Heading font", "Orbitron"); shot("heading-orbitron"); top_of_page(); shot("both"); back(); time.sleep(2); shot("gallery"); tap("Menu"); shot("menu"); tap("Settings"); time.sleep(1)
    pick("Heading font", "Same as app"); top_of_page(); shot("same"); 
    add("lobster.ttf"); shot("added"); check(nodes("Lobster"), "a font file is added"); add("fontpack.zip"); shot("added-zip"); check(nodes("Pacifico"), "a zip works too")
    add("notafont.ttf"); shot("not-a-font"); check("No TTF or OTF font found." in texts(), "a wrong file is explained"); tap("OK")
    pick("App font", "Lobster"); shot("app-own"); pick("Heading font", "Pacifico"); top_of_page(); shot("own-both"); back(); time.sleep(2); shot("gallery-own")
    sh("shell", "am", "force-stop", P); start(); time.sleep(5); shot("restarted"); settings(); shot("restarted-settings")
    pick("Watch face fonts", "Orbitron Bold"); shot("orbitron-off")
    for name in ("Lobster", "Pacifico"): show("Your fonts"); tap("Remove " + name); shot("remove"); tap("Remove"); time.sleep(2); check(not nodes(name), name + " can be removed")
    top_of_page(); shot("back-to-roboto"); back(); time.sleep(2); shot("gallery-after")
if PART == "fontface":
    settings(); add("lobster.ttf"); check(nodes("Lobster"), "a font file is added"); pick("Watch face fonts", "Oswald Bold"); shot("oswald-off"); back()
    panel_face("panel.png"); sh("push", "panel.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose(["face.png"], "face.png"); check(wait("Detect parts"), "opens in crop"); tap("Detect parts"); edited("editor opens")
    def touch(x, y):
        head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
        top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
        sh("shell", "input", "tap", str(int(54 + x * 972 / 466)), str(int(top + y * 972 / 466))); time.sleep(2)
    def chip(label):
        """In the row of fonts, which has Add font or Sans in it."""
        for _ in range(4):
            b = nodes("Match color and font")
            if b: break
            sh("shell", "input", "swipe", "15", "1500", "15", "1000", "400"); time.sleep(1)
        y = b[0][1] - 330
        for _ in range(12): sh("shell", "input", "swipe", "200", str(y), "1000", str(y), "120")
        time.sleep(1)
        for _ in range(40):
            for n in nodes(label):
                if n[0] < 960: sh("shell", "input", "tap", str((n[0] + min(n[2], 1060)) // 2), str((n[1] + n[3]) // 2)); time.sleep(3); say("picked", label); return
            sh("shell", "input", "swipe", "900", str(y), "300", str(y), "400"); time.sleep(1)
        shot("missing"); say("FAIL: no chip", label, texts()); sys.exit(1)
    touch(230, 215)
    chip("Add font"); file("notafont.ttf"); shot("bad-file"); check("No TTF or OTF font found." in texts(), "a wrong file is explained in the editor"); tap("OK")
    chip("Add font"); file("fontpack.zip"); shot("added"); top_of_page(); time.sleep(2); shot("pacifico-clock")
    tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("preview"); back()
    to_build(); shot("install"); names, script = package("fonts"); check(len(names) > 20, "the face is made"); time.sleep(6); sh("shell", "am", "force-stop", P); start(); tap("My Faces"); check(wait("Edit My face", 60), "it is in My Faces"); tap("Edit My face"); check(wait("Edit parts", 60), "opens again"); time.sleep(4); shot("reopened"); back(); time.sleep(1); check("Save changes?" not in texts(), "nothing to save")
    settings(); show("Your fonts"); tap("Remove Pacifico"); tap("Remove"); time.sleep(1); back(); tap("Edit My face"); check(wait("Edit parts", 60), "opens without its font"); time.sleep(4); shot("font-gone")
    tap("Preview"); time.sleep(5); shot("font-gone-preview"); check(any("Pick another font" in t for t in texts()), "says what to do"); tap("OK")
    touch(230, 215); chip("Orbitron Bold"); top_of_page(); tap("Preview"); check(wait("Fast forward", 60), "works with another font"); time.sleep(2); shot("fixed")
if PART in ("pixel", "pixelfont"):
    pixel_face("pixel.png"); os.makedirs("shots", exist_ok=True); subprocess.run(["cp", "pixel.png", "shots/original.png"]); sh("push", "pixel.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose(["face.png"], "face.png"); check(wait("Detect parts"), "opens in crop"); tap("Detect parts"); edited("editor opens")
    def nodes(label): return [tuple(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())) for n in re.findall(r"<node[^>]*>", dump()) if f'text="{label}"' in n]
    def touch(x, y):
        head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
        top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
        sh("shell", "input", "tap", str(int(54 + x * 972 / 466)), str(int(top + y * 972 / 466))); time.sleep(2)
    def low(): sh("shell", "input", "swipe", "15", "1700", "15", "1100", "400"); time.sleep(2)
    def chip(row, label):
        """In the row of chips that has [row] in it."""
        for _ in range(4):
            b = nodes(row)
            if b and b[0][1] < 2000: break
            low()
        y = (b[0][1] + b[0][3]) // 2
        for _ in range(30):
            for n in nodes(label):
                if n[0] < 960 and abs((n[1] + n[3]) // 2 - y) < 90: sh("shell", "input", "tap", str((n[0] + min(n[2], 1060)) // 2), str((n[1] + n[3]) // 2)); time.sleep(3); say("picked", label); return
            sh("shell", "input", "swipe", "900", str(y), "300", str(y), "400"); time.sleep(1)
        shot("missing"); say("FAIL: no chip", label, texts()); sys.exit(1)
if PART == "pixel":
    shot("editor"); tap("Layers"); time.sleep(1); t = " ".join(layers()); shot("layers")
    for _ in range(3): sh("shell", "input", "swipe", "300", "2000", "300", "1300", "400"); time.sleep(1); t += " ".join(layers())
    for part in ("Digital time", "Date", "AM or PM", "Seconds", "Battery", "Steps", "Calories", "Temperature", "Week number"): say("PASS" if part in t else "FAIL", part, "was found")
    check("Heart rate" not in t and "Weekday" not in t, "nothing was made up"); back(); time.sleep(1)
    tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(3); shot("preview"); back()
    touch(233, 137); shot("date"); check("Date" in texts(), "the date is selected"); low(); shot("date-panel"); tap("Capitals"); time.sleep(2); top_of_page(); shot("date-capitals"); low(); tap("Capitals")
    top_of_page(); touch(157, 99); shot("battery"); check("Battery" in texts(), "the battery is selected"); top_of_page(); touch(384, 330); shot("week"); check("Week number" in texts(), "the week is selected"); top_of_page(); touch(183, 330); low(); shot("temperature")
    to_build(); shot("install"); names, script = package("pixel"); check(all(w in script for w in ("dateWrite", "second_startX", "getUTC" if "thursday" in script else "Date.UTC")), "date, seconds and week are on the watch")
if PART == "pixelfont":
    shot("editor"); low(); shot("font-row"); check("Font for whole face" in texts(), "the font can be picked for the whole face")
    chip("As in picture", "Orbitron Bold"); top_of_page(); time.sleep(2); shot("orbitron"); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(3); shot("orbitron-preview"); back()
    touch(82, 330); low(); low(); shot("steps-panel"); chip("Outfit Medium", "Teko Bold"); shot("steps-teko"); tap("Use font for whole face"); time.sleep(2); top_of_page(); shot("teko-all"); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(3); shot("teko-preview"); back()
    back(); check("Save changes?" in texts(), "asks to save"); tap("Save"); check(wait("Edit My face", 90), "saved"); tap("Edit My face"); check(wait("Edit parts", 60), "opens again"); time.sleep(4); shot("reopened")
    low(); 
    for _ in range(12): sh("shell", "input", "swipe", "200", str(nodes("Font for whole face")[0][3] + 90), "1000", str(nodes("Font for whole face")[0][3] + 90), "120")
    time.sleep(1); tap("As in picture"); time.sleep(3); top_of_page(); shot("as-in-picture"); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(3); shot("as-in-picture-preview")
if PART == "degrees":
    panel_face("panel.png"); sh("push", "panel.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose(["face.png"], "face.png"); check(wait("Detect parts"), "opens in crop"); tap("Detect parts"); edited("editor opens")
    def touch(x, y):
        head = [n for n in re.findall(r"<node[^>]*>", dump()) if "drag to move" in n][0]
        top = int(re.search(r'bounds="\[\d+,\d+\]\[\d+,(\d+)\]"', head).group(1)) + 40
        sh("shell", "input", "tap", str(int(54 + x * 972 / 466)), str(int(top + y * 972 / 466))); time.sleep(2)
    def chosen():
        nodes = re.findall(r"<node[^>]*>", dump()); out = {}
        for i, node in enumerate(nodes):
            for name in ("°F", "°C"):
                if f'text="{name}"' in node: out[name] = next('checked="true"' in m for m in nodes[i::-1] if 'checkable="true"' in m)
        say("units", out); return out
    touch(343, 301); shot("temperature"); check("Temperature" in texts(), "the temperature is selected"); check(chosen() == {"°F": True, "°C": False}, "a phone from the US starts with Fahrenheit")
    tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("fahrenheit"); back()
    to_build(); shot("install"); names, script = package("degrees"); check("now * 9 / 5 + 32" in script and "unit !== 1" in script, "the watch converts to Fahrenheit")
    back(); time.sleep(1); top_of_page(); touch(343, 301); tap("°C"); check(chosen() == {"°F": False, "°C": True}, "Celsius can be chosen"); time.sleep(2); shot("celsius-editor")
    tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("celsius"); back(); back(); check("Save changes?" in texts(), "asks to save"); tap("Save"); check(wait("Edit My face", 90), "saved")
    tap("Edit My face"); check(wait("Edit parts", 60), "opens again"); time.sleep(4); touch(343, 301); check(chosen() == {"°F": False, "°C": True}, "the unit is kept")
if PART in ("edit", "edit2", "edit3", "shapes", "shapes2", "sliders"):
    from PIL import Image, ImageChops; import io
    files = art(); panel_face("panel.png"); sh("push", "panel.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    def place(x, y): return str(int(44 + x * 992 / 466)), str(int(332 + y * 992 / 466))
    def touch(x, y): sh("shell", "input", "tap", *place(x, y)); time.sleep(2)
    def face(): return Image.open(io.BytesIO(sh("exec-out", "screencap", "-p"))).convert("RGB").crop((44, 332, 1036, 1324))
    def low(): sh("shell", "input", "swipe", "15", "2150", "15", "1600", "400"); time.sleep(2)
    def fixed(tag):
        a = face(); low(); shot(tag + "-scrolled"); check(ImageChops.difference(a, face()).getbbox() is None, "the face stays while scrolling: " + tag); sh("shell", "input", "swipe", "15", "1600", "15", "2200", "200"); time.sleep(2)
    sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose(["face.png"] + files, "face.png"); check(wait("Detect parts"), "opens in crop"); time.sleep(1); shot("crop"); tap("Detect parts"); edited("editor opens"); tap("Add")
if PART == "edit":
    tap("Face"); shot("face"); fixed("face"); tap("Add"); shot("add-values"); fixed("add"); tap("Hands"); shot("add-hands"); tap("Images"); shot("add-images"); tap("Taps"); shot("add-taps")
    tap("Layers"); shot("layers"); fixed("layers")
    touch(233, 230); shot("time-style"); fixed("time-style"); tap("Options"); shot("time-options"); tap("Position"); shot("time-position")
    before = [t for t in texts() if t.startswith("x ")]; tap("Right"); tap("Down"); check(before != [t for t in texts() if t.startswith("x ")], "arrows move the part")
    touch(343, 301); shot("other-part"); check("Position" in texts() and "Left" in texts(), "the tab stays for the next part"); tap("Options"); shot("temperature-options")
    back(); check("Layers" in texts() and "Close" not in texts(), "back closes the panel, not the editor")
    tap("Add"); tap("Values"); tap("Text"); time.sleep(2); shot("text-new"); field = find("Good day!") or find("Text"); sh("shell", "input", "tap", "540", "1600"); time.sleep(3); shot("keyboard"); back(); time.sleep(1); shot("keyboard-closed")
    if "Close" in texts(): tap("Close")
if PART == "edit2":
    tap("Taps"); tap("Cycle values"); time.sleep(2); shot("cycle-values"); fixed("cycle"); tap("Opens"); shot("cycle-opens"); tap("Position"); shot("cycle-position"); tap("Close")
    tap("Taps"); tap("Open an app"); time.sleep(2); shot("app-opens"); tap("Delete"); check("Close" not in texts(), "delete closes the panel")
    tap("Hands"); tap("Plain hands"); time.sleep(3); shot("hands-added"); tap("Close") if "Close" in texts() else None
    tap("Layers"); tap("Minute hand"); time.sleep(1); shot("hand-style"); tap("Options"); shot("hand-options"); tap("Position"); shot("hand-position"); tap("Close")
    tap("Add"); tap("Images"); tap("Image or GIF"); choose(["face.png"] + files, "ball.gif"); shot("image-options"); tap("Position"); shot("image-position"); tap("Close")
    tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("preview"); back()
    tap("Menu"); shot("menu"); back()
    sh("shell", "cmd", "uimode", "night", "yes"); time.sleep(3); tap("Face"); shot("dark"); touch(233, 230); shot("dark-part"); tap("Close") if "Close" in texts() else None; sh("shell", "cmd", "uimode", "night", "no"); time.sleep(3)
    tap("Build"); check(wait("Install over Bluetooth", 90), "watch face builds"); shot("install"); back(); check(wait("Edit face", 30), "back to the editor"); time.sleep(2); shot("returned")
    back(); check("Save changes?" in texts(), "leaving still asks to save"); shot("save")
if PART == "edit3":
    tap("Values"); tap("Text"); time.sleep(2); sh("shell", "input", "tap", "540", "1725"); time.sleep(4); shot("keyboard"); check("mInputShown=true" in sh("shell", "dumpsys", "input_method").decode("utf8", "replace"), "keyboard is open")
    sh("shell", "input", "text", "abc"); time.sleep(2); shot("typed"); back(); time.sleep(1); shot("keyboard-closed"); tap("Close"); tap("Face"); low(); p = find("Name on the watch"); sh("shell", "input", "tap", "540", str(p[1] + 60)); time.sleep(4); shot("name-keyboard"); back(); time.sleep(1)
    tap("Add"); tap("Hands"); tap("Hour hand in picture"); time.sleep(4); shot("pick"); check("Select hour hand" in texts(), "the title says what to select"); touch(158, 200); time.sleep(3); shot("picked"); fixed("pick"); low(); tap("Cancel"); check("Edit face" in texts() and "Hour hand in picture" in texts(), "cancel returns to Add")
    tap("Plain hands"); time.sleep(3); shot("plain-hands"); tap("Position"); shot("plain-position"); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(2); shot("plain-preview"); back()
if PART == "shapes":
    tap("Shapes"); shot("add-shapes"); tap("Rectangle"); time.sleep(3); shot("rectangle"); check("Rectangle 1" in texts() and "Filled" in texts(), "a shape opens its style")
    tap("Custom color"); time.sleep(1); shot("custom-color"); sh("shell", "input", "tap", "300", str(find("Hue")[1] + 100)); time.sleep(1); shot("custom-hue"); tap("Use color"); time.sleep(2); shot("custom-used")
    tap("Filled"); time.sleep(2); shot("outline"); check(any(t.startswith("Outline 6") for t in texts()), "a shape can be an outline"); tap("Filled"); low(); shot("style-end")
    tap("Position"); shot("position"); low(); shot("position-end"); tap("Send to back"); time.sleep(2); shot("behind")
    sh("shell", "input", "swipe", "15", "1600", "15", "2200", "200"); time.sleep(1); size = [t for t in texts() if "Width" in t or "Height" in t]
    sh("shell", "input", "swipe", *place(312, 283), *place(372, 323), "900"); time.sleep(2); shot("resized"); new = [t for t in texts() if "Width" in t or "Height" in t]; say(size, new); check(size != new, "dragging the corner resizes")
    tap("Close"); tap("Layers"); low(); low(); shot("layers")
if PART == "shapes2":
    for k in ("Circle", "Line", "Triangle", "Diamond", "Hexagon", "Star"):
        tap("Shapes"); tap(k); time.sleep(2); shot(k.lower()); sh("shell", "input", "swipe", *place(233, 233), *place({"Circle": 120, "Line": 233, "Triangle": 340, "Diamond": 120, "Hexagon": 340, "Star": 233}[k], {"Circle": 120, "Line": 70, "Triangle": 120, "Diamond": 340, "Hexagon": 340, "Star": 390}[k]), "900"); time.sleep(2); tap("Close")
    shot("all"); touch(233, 72); check("Line 2" in texts(), "a thin line can be tapped"); tap("Position"); low(); y = find("Turned 0°")[1] + 100; sh("shell", "input", "tap", "300", str(y)); time.sleep(2); shot("turned"); tap("Close")
    tap("Build"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(1); shot("install"); check("Edit" in texts(), "the face page has an edit link"); names, script = package("shapes"); check(all(f"assets/image{i}.png" in names for i in range(1, 7)), "all shapes are on the watch")
    top_of_page(); tap("Edit"); check(wait("Edit face", 30), "edit returns to the editor"); time.sleep(8); shot("edited")
    sh("shell", "am", "force-stop", P); start(); tap("My Faces"); time.sleep(3); shot("my-faces"); tap("My face"); check(wait("Install over Bluetooth", 60), "saved face opens"); time.sleep(3); shot("saved"); tap("Edit"); check(wait("Edit face", 60), "a saved face opens in the editor"); time.sleep(4); shot("saved-edit"); touch(120, 120); check("Circle 1" in texts() and "Filled" in texts(), "a shape stays a shape after saving"); shot("saved-shape")
if PART == "sliders":
    tap("Shapes"); tap("Rectangle"); time.sleep(3); low(); shot("before"); y = find("Rounded corners 0%")[1] + 100
    sh("shell", "input", "swipe", "46", str(y), "500", str(y), "500"); time.sleep(2); shot("dragged"); t = texts(); check("Rectangle 1" in t and any(x.startswith("Rounded corners") and x != "Rounded corners 0%" for x in t), "a drag from the start moves the slider")
crash = sh("logcat", "-d", "-b", "crash").decode("utf8", "replace")
check(P not in crash, "no crash logged"); check("ANR in " + P not in sh("logcat", "-d").decode("utf8", "replace"), "app never froze"); say("ALL PASSED")
if PART in ("stack", "bands", "slant", "dial", "chrono"):
    sys.path.insert(0, "ci"); import faces
    faces.FACES[PART]("stand.png"); subprocess.run(["cp", "stand.png", "shots/original.png"]); sh("push", "stand.png", "/sdcard/Pictures/face.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose(["face.png"], "face.png"); check(wait("Detect parts"), "opens in crop"); tap("Detect parts"); edited("editor opens")
    open("shots/read.txt", "wb").write(sh("logcat", "-d", "-v", "raw", "-s", "AmazWatch")); shot("editor"); parts, spot = {
        "stack": (("Hours", "Minutes", "AM or PM", "Seconds", "Steps", "Calories", "Heart rate", "Temperature"), (233, 180)),
        "bands": (("Digital time", "Weekday", "Day of month", "Month", "Seconds", "Steps", "Battery", "Heart rate", "Temperature", "Today's high", "AM or PM"), (322, 105)),
        "slant": (("Hours", "Minutes", "Seconds", "Day of month", "Month", "Steps", "Calories", "Heart rate"), (297, 160)),
        "chrono": (("Digital time", "Seconds", "Weekday", "Day of month", "Hour hand", "Minute hand", "Second hand", "Opens Heart rate", "Opens Workout"), (233, 325)),
        "dial": (("Hour hand", "Minute hand", "Day of month", "Steps", "Battery", "Heart rate"), (114, 109))}[PART]
    tap("Layers"); time.sleep(1); t = " ".join(texts()); shot("layers")
    for _ in range(4): sh("shell", "input", "swipe", "300", "2000", "300", "1300", "400"); time.sleep(1); t += " ".join(texts())
    t = t.replace("&apos;", "'").replace("&#39;", "'"); shot("layers-end")
    for part in parts: say("PASS" if part in t else "FAIL", part, "was found")
    tap("Face"); tap("Preview"); check(wait("Fast forward", 60), "preview opens"); time.sleep(3); shot("preview"); back(); wait("Edit face")
    sh("shell", "input", "tap", str(int(44 + spot[0] * 992 / 466)), str(int(332 + spot[1] * 992 / 466))); time.sleep(2); shot("selected"); tap("Close")
    if PART == "chrono": sh("shell", "input", "tap", str(int(44 + 345 * 992 / 466)), str(int(332 + 233 * 992 / 466))); time.sleep(2); shot("heart"); tap("Close")
    tap("Build"); check(wait("Install over Bluetooth", 90), "watch face builds"); time.sleep(1); shot("install"); names, script = package(PART)
    time.sleep(10); sh("shell", "am", "force-stop", P); start(); tap("My Faces"); time.sleep(3); tap("My face"); check(wait("Install over Bluetooth", 60), "saved face opens"); time.sleep(3); tap("Edit"); check(wait("Edit face", 60), "opens again"); time.sleep(4); shot("reopened")
if PART == "reads":
    sys.path.insert(0, "ci"); import faces
    FACES = {k: v for k, v in faces.FACES.items() if k.startswith("chrono")}
    for name, draw in FACES.items():
        draw("stand.png"); subprocess.run(["cp", "stand.png", f"shots/{name}-original.png"]); sh("push", "stand.png", f"/sdcard/Pictures/{name}.png")
    sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    for name in FACES:
        sh("logcat", "-c"); sh("shell", "am", "force-stop", P); start(); tap("Create"); tap("Choose image or GIF"); choose([f + ".png" for f in reversed(FACES)], name + ".png"); check(wait("Detect parts"), "opens in crop"); tap("Detect parts"); edited("editor opens"); shot(name)
        open(f"shots/{name}-read.txt", "wb").write(sh("logcat", "-d", "-v", "raw", "-s", "AmazWatch"))
