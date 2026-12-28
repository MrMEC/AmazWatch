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
NEW = [("Beer Time", "mmolotov"), ("Big Numbers", "RTeran"), ("Dual Rings Analog", "sjuhas1"), ("Hands8", "dtsd"),
       ("modular-wellness", "roto1212"), ("Night Mountains", "antann"), ("P-Tek", "sebo-b"), ("Prayer Times", "yshalsager"), ("Rampart GMT", "soumiks17")]
sh("logcat", "-c"); sh("shell", "wm", "size", "1080x2340"); sh("shell", "wm", "density", "540")
sh("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity")
check(wait("Open source (69)", 40), "gallery lists 69 open source faces"); time.sleep(4); shot("gallery")
for name, maker in NEW[int(PART)::2]:
    tap("Search"); sh("shell", "input", "text", name.replace(" ", "%s")); time.sleep(4); sh("shell", "input", "keyevent", "111"); time.sleep(2); shot("search")
    spots = [n for n in re.findall(r"<node[^>]*>", dump()) if f'text="{name}"' in n and "EditText" not in n]
    if not spots: check(False, "found " + name)
    b = list(map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', spots[0]).groups()))
    sh("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
    ok = wait("Install over Bluetooth", 25)
    if not ok:
        say("RETRY", name, texts()); tap("OK"); sh("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); ok = wait("Install over Bluetooth", 25)
    t = texts(); shot("install")
    check(ok and any(maker in x for x in t), "opens and is ready to install: " + name)
    sh("shell", "am", "force-stop", P); sh("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity"); wait("Open source (69)", 30)
crash = sh("logcat", "-d", "-b", "crash").decode("utf8", "replace")
check(P not in crash, "no crash logged"); say("ALL PASSED")
