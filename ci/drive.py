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
want = sys.argv[1]
sh("logcat", "-c")
sh("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity")
check(wait("Choose screenshot"), "app opens"); shot("home")
tap("Settings"); time.sleep(1); shot("settings"); t = texts()
check("Build number" in t and want in t, f"Settings shows build {want}")
check("Choose screenshot" not in t, "screen behind Settings is hidden from screen readers")
sh("shell", "input", "keyevent", "4"); time.sleep(1)
check("Choose screenshot" in texts(), "system back closes Settings")
sh("push", "sample/preview.png", "/sdcard/Pictures/face.png")
sh("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
tap("Choose screenshot"); time.sleep(4); shot("picker")
m = [n for n in re.findall(r"<node[^>]*>", dump()) if re.search(r'content-desc="(Photo|Media|Screenshot)[^"]* (on|taken)', n)]
if not m: say("FAIL picker", dump()[:6000]); sys.exit(1)
x = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', m[0]).groups()))
sh("shell", "input", "tap", str((x[0] + x[2]) // 2), str((x[1] + x[3]) // 2)); time.sleep(2)
check(wait("Detect parts"), "picked picture opens in crop")
sh("shell", "input", "swipe", "300", "900", "480", "1000", "500"); time.sleep(1); shot("crop-moved")
tap("Settings"); tap("Back"); shot("crop-after-settings")
tap("Reset"); tap("Detect parts")
wait("Check what was found", 90)
for _ in range(90):
    if "Finding the time and complications" not in texts(): break
    time.sleep(1)
check("Finding the time and complications" not in texts(), "detection finishes"); time.sleep(2); shot("edit")
if not find("Build watch face"): sh("shell", "input", "swipe", "540", "1800", "540", "700", "400")
tap("Build watch face")
check(wait("Install", 90), "watch face builds"); shot("install")
tap("Settings"); shot("settings-from-install"); tap("Back")
check("Install" in texts(), "returns to Install")
crash = sh("logcat", "-d", "-b", "crash").decode("utf8", "replace")
check(P not in crash, "no crash logged"); say("ALL PASSED")
