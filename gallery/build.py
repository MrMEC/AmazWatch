"""Builds the gallery: every face in sources.json, from its author's published source, for the GTR 4.

    npm install -g @zeppos/zeus-cli@1.9.3
    pip install pillow
    python3 gallery/build.py <empty work folder> [owner/repository ...]

With repositories named, builds only those and leaves the other faces as they are.

Writes catalog.json, faces/<id>.zpk, previews/<id>.webp and licenses/ next to this file. A face that does not
build, or that Zepp's own tool does not offer for the GTR 4, is left out and named at the end.
"""

import hashlib
import io
import json
import re
import shutil
import subprocess
import sys
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
GTR_4 = 7930113  # international model
GTR_4_MODELS = (GTR_4, 7930112, 7864577)
GTR_4_BUILD = ("NXP", "466x466")  # chip and screen, which some packages list instead of the model
PREVIEW = 320


def checkout(source, work):
    folder = work / source["repo"].replace("/", "__")
    subprocess.run(["git", "init", "-q", folder], check=True)
    git = ["git", "-C", folder]
    subprocess.run([*git, "fetch", "-q", "--depth", "1", f"https://github.com/{source['repo']}", source["commit"]], check=True)
    subprocess.run([*git, "checkout", "-q", "FETCH_HEAD"], check=True)
    return folder


def adapt(folder, source):
    """Changes the few settings in sources.json that let Zepp's tool build a face for the GTR 4."""
    file = folder / "app.json"
    app = json.loads(file.read_text("utf-8-sig"))
    if "app_id" in source:  # some makers leave the number open
        app["app"]["appId"] = source["app_id"]
    if source.get("add_gtr_4"):  # made for another watch with the same round 466 x 466 screen
        name, target = next((n, t) for n, t in app["targets"].items() if t.get("designWidth") == 466)
        target["platforms"] = [{"name": "Amazfit GTR 4", "deviceSource": model} for model in GTR_4_MODELS]
        app["targets"] = {name: target}
    file.write_text(json.dumps(app, ensure_ascii=False, indent=2))


def package_for_watch(zab_file):
    with zipfile.ZipFile(zab_file) as zab:
        for entry in json.loads(zab.read("manifest.json"))["zpks"]:
            if any(
                p.get("deviceSource") == GTR_4 or (p.get("cpuPlatform"), p.get("screenResolution")) == GTR_4_BUILD
                for p in entry["platforms"]
            ):
                return zab.read(entry["name"])
    raise ValueError("not offered for the GTR 4")


def check(package):
    with zipfile.ZipFile(io.BytesIO(package)) as zpk:
        device = zpk.read("device.zip")
    with zipfile.ZipFile(io.BytesIO(device)) as files:
        app = json.loads(files.read("app.json"))
        if files.testzip() or app["app"]["appType"] != "watchface":
            raise ValueError("not a working watch face package")
    return app


def preview(folder, names, target):
    file = next((folder / n for n in names if (folder / n).exists()), None)
    if file is None:
        raise ValueError("no preview picture")
    picture = Image.open(file).convert("RGBA")
    black = Image.new("RGBA", picture.size, "black")
    black.alpha_composite(picture)
    black.convert("RGB").resize((PREVIEW, PREVIEW), Image.LANCZOS).save(target, "WEBP", quality=85)


def build(job):
    source, root, folder = job
    name = folder.name if folder != root else source["repo"].split("/")[1]
    try:
        shutil.rmtree(folder / "dist", ignore_errors=True)
        if source.get("add_gtr_4") or "app_id" in source:
            adapt(folder, source)
        if source.get("install"):
            install = ["npm", "install", "--ignore-scripts", "--no-audit", "--no-fund"]
            subprocess.run(install, cwd=folder, check=True, capture_output=True, timeout=300)
        run = subprocess.run(["zeus", "build"], cwd=folder, stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=300)
        archives = list((folder / "dist").glob("*.zab"))
        if len(archives) != 1:
            raise ValueError("build failed: " + (run.stdout + run.stderr)[-300:])
        package = package_for_watch(archives[0])
        app = check(package)["app"]
        # Named after the author too, so two authors can use the same face name.
        face_id = re.sub(r"[^a-z0-9]+", "-", f"{source['repo'].split('/')[0]}-{name}".lower()).strip("-")
        preview(folder, source["previews"], HERE / "previews" / f"{face_id}.webp")
        (HERE / "faces" / f"{face_id}.zpk").write_bytes(package)
        path = folder.relative_to(root).as_posix()
        address = f"https://github.com/{source['repo']}/tree/{source['commit']}" + ("" if path == "." else f"/{path}")
        return {
            "id": face_id, "name": app["appName"], "author": source["author"], "license": source["license"],
            "version": app["version"]["name"], "source": address,
            "sha256": hashlib.sha256(package).hexdigest(), "size": len(package),
        }
    except Exception as problem:  # one broken face must not stop the others
        return f"{source['repo']} {name}: {problem}"


def main():
    work = Path(sys.argv[1]).resolve()
    only = set(sys.argv[2:])
    kept = []
    if only:
        marks = tuple(f"https://github.com/{repo}/" for repo in only)
        kept = [f for f in json.loads((HERE / "catalog.json").read_text())["faces"] if not f["source"].startswith(marks)]
    else:
        for name in ("faces", "previews", "licenses"):
            shutil.rmtree(HERE / name, ignore_errors=True)
            (HERE / name).mkdir()
    jobs = []
    for source in json.loads((HERE / "sources.json").read_text()):
        if only and source["repo"] not in only:
            continue
        root = checkout(source, work)
        # The licences ask that their text travels with the faces.
        shutil.copy(next(root.glob("LICENSE*")), HERE / "licenses" / (source["repo"].replace("/", "__") + ".txt"))
        jobs += [(source, root, f.parent) for f in sorted(root.glob(source["faces"] + "/app.json"))]
    with ThreadPoolExecutor(4) as pool:
        results = list(pool.map(build, jobs))
    faces = sorted(kept + [r for r in results if isinstance(r, dict)], key=lambda f: f["name"].lower())
    (HERE / "catalog.json").write_text(json.dumps({"faces": faces}, indent=1, ensure_ascii=False) + "\n")
    print(f"{len(faces)} faces, {sum(f['size'] for f in faces) / 1e6:.1f} MB")
    print("Left out:", *(r for r in results if isinstance(r, str)), sep="\n  ")


if __name__ == "__main__":
    main()
