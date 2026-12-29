# AmazWatch

Turns a screenshot into an installable watch face for the **Amazfit GTR 4**.

Choose a screenshot or an animated GIF, fit it to the circle, correct the detected parts, build, install.
Or start empty and add your own images: a background, hour and minute hands, and still or moving pictures.
Or install a ready-made face from the gallery on the home screen. My Faces keeps the faces installed with the app and
Favorites those marked with a heart. Settings has light, dark and system themes and two or three faces per row.

## What has and has not been tested

| Checked | How |
| --- | --- |
| Hand detection, background cleaning, text sorting, image encoding, packaging | Automated tests in `core/src/test` |
| Generated project builds | Built with Zepp's own packager (zpm 3.5.0) without errors |
| On-phone package has the official shape | Same files and image headers as Zepp's packager. One difference: opaque backgrounds are stored as RGB565, which Zepp uses for images without transparency |
| Generated scripts run and every image they name exists | Run against a stand-in for the watch runtime |
| The app builds | Full Gradle build on GitHub Actions |

**Not tested:** the app on a phone, and a face on a real watch.
Install `sample/face.zpk` before anything else. If it shows up and runs, the package format is right.

The Active 2 (Round) has the same screen and is defined in `DeviceSpec` too; change `GTR_4` to
`ACTIVE_2_ROUND` in `FaceViewModel` to build for it.

## Get the APK

- **GitHub:** download `AmazWatch.apk` from the newest entry under Releases. Every push to `main` tests,
  builds and publishes one.
  Settings (in the menu at the top right of the app) shows the installed build number, which matches the release name.
- **Android Studio:** open the folder and press Run.

## Architecture

```mermaid
flowchart LR
  subgraph app [app - Android]
    UI[Compose screens] --> VM[FaceViewModel]
    VM --> GAL[Gallery]
    VM --> DET[OnDeviceDetector / VisionModelDetector]
    VM --> INST[FaceServer, Installers]
    GL[CanvasGlyphRenderer]
  end
  subgraph core [core - plain Kotlin, no Android]
    HD[HandDetector, TextClassifier] --> LAY[WatchfaceLayout]
    LAY --> FB[FaceBuilder + Inpainter]
    FB --> GEN[WatchfaceProjectGenerator]
    GEN --> ZPK[ZpkPackager + TgaEncoder]
  end
  DET --> HD
  GL --> FB
  VM --> FB
  ZPK --> INST
  GAL --> INST
```

| Need | Choice | Why |
| --- | --- | --- |
| UI | Jetpack Compose with Material 3 (Material You) components only, one ViewModel, StateFlow | A handful of screens and one state object |
| Text detection | ML Kit (bundled) | Offline |
| Hand detection | Own Kotlin code | Uses clock geometry; OpenCV would add tens of MB |
| Hard dials | Vision model, optional, your API key | Copes with textures and sub-dials |
| Network | HttpURLConnection, a small ServerSocket server | A handful of plain requests, so Retrofit is not worth it |
| Storage | SharedPreferences, plus a file per installed face (`Library`) | Two short lists; a database is not worth it |

## Corrections to the original brief

- Watch faces use `watchface/index.js`. `page/index.js` is for mini apps.
- The watch does not read PNG. Assets keep the `.png` name but hold a TGA variant (`TgaEncoder`).
- The container is `.zab` > `.zpk` > `device.zip`. Zepp's QR install takes the `.zpk`.
- `hmUI` is a global only at API level 1. The watch supports API 3.5, but the generated faces target
  1.0 so that the phone does not need a JavaScript bundler.

## Pipeline

1. **Crop.** Pan, zoom and rotate under a round window, then render at 466 x 466.
2. **Detect.** ML Kit reads text; `TextClassifier` decides what each piece means. `ClockFinder` finds a digital
   clock by its shape, tall characters around a colon, so digits that nobody can read still count. `ShapeReader`
   compares short values with the open source fonts and finds those that ML Kit skips. `HandDetector`
   compares each ring of the dial with its median colour, then picks the hour and minute hands that
   agree with each other.
   `FigureHandFinder` looks for a figure whose arms are the hands: narrow arms that end in wider hands and run into
   a body. It keeps their exact shape, and the hour arm is made shorter when both are equally long.
3. **Correct.** Hands that were not found can be selected with a tap (`MagicWand`). Drag boxes and hand tips. Bare numbers are guesses: 72 could be heart rate or anything else.
4. **Clean.** Pixels under hands are filled from the same ring, so tick tracks survive. Text boxes get
   a smooth fill, which blurs any texture behind them.
   Progress bars (`MeterFinder`: rows or grids of blocks, plain bars, arcs) are recognised by their two colours.
   `MeterLinker` ties each one to the value beside it, using how full it is as a hint; a ring that fits no value shows the seconds.
5. **Make assets.** Hands are lifted from the picture or redrawn. Digits are always redrawn, because a screenshot
   shows only a few of the ten. `FontMatcher` compares them with the shapes of about 2,500 open source fonts and the app
   downloads the closest one from Google Fonts, or for seven-segment digits from `fonts/`. The face holds the drawn
   digits; the shared source also holds the font file. `fonts/build.py` makes the index of shapes.
6. **Generate and package.** `WatchfaceLayout.layers` is the order from bottom to top; the watch stacks widgets in the
   order in which the script makes them.

### Images, GIFs and layers

- "Flip from 12:00 to 6:00" mirrors images and hands for half of the day, so a figure faces the other way. The watch cannot
  mirror pictures, so the face holds each of them twice and shows one. Hands keep their angle, and text is not mirrored.
- Android cannot hand out the pictures of a GIF, so `GifReader` reads them. The watch plays numbered pictures at an even
  pace (`IMG_ANIM`), so a GIF becomes at most 36 pictures at up to 15 a second. A long GIF first gets fewer pictures a
  second, down to 8, and then loses its end. Zepp states no limits; its own animated sample shows 23 full-screen pictures.
- An animated background stores only what differs from its first picture. Animations stop on the always-on display.
- A GIF chosen in Create is searched for text only: a hand or bar found in one picture would keep moving in the others.
- Text keeps to the left, center or right of its box. The watch can hold only one end of a time without a leading zero in
  place, so such a face has two clocks and shows the one that fits the hour. Old text is wiped out where it was found, also
  after its box was moved (`Leftovers`).
- An image for a hand should point up (or be turned with **Turn 90°**). A plain background around it is removed (`Cutout`).
- Once a face has its own images or layer order, the editor draws the face as the watch will show it (`EditorParts`).

### Editor

The face stays in place and only the tabs below it scroll (`EditorFrame`). **Face**, **Add** and **Layers** are about the
whole face. A selected part has its own tabs, such as **Style** and **Position** (`FaceState.panel`), and back closes them.

Shapes (`Shape`) are image layers that are drawn again after every change, so they stay sharp. They never flip with a figure.

### Preview

`LiveFace` shows a made face at the phone's time, in the editor, after building and from My Faces. Fast forward goes once
around the dial in 24 seconds. Values such as steps are samples. Gallery and downloaded faces are compiled code, so they
have only a still picture.

Known limits: busy dials with sub-dials confuse the on-device hand detection; photos taken at an angle
are not straightened; sub-dial hands, progress arcs, seconds and AM/PM are not generated; text always
follows a straight line. Digital time follows the watch's 12/24-hour setting, but no AM/PM mark is drawn.

## Installing

### Directly over Bluetooth

**Install over Bluetooth** sends the face to the paired watch while Zepp stays connected. Android lets several
apps share one Bluetooth connection, and the file transfer itself needs no key. `WatchInstaller` handles the
connection and `FaceTransfer` the conversation. This is how other watch face apps work; it has only been tested
here against a simulated watch.

### Zepp app (keeps your normal setup)

Zepp Developer Mode reads a QR code such as `zpkd1://host/path/face.zpk` and downloads that file. The app
offers the face on `127.0.0.1` with `FaceServer`, so Zepp fetches it from the same phone and nothing is
uploaded. A foreground service keeps that link alive for 20 minutes while Zepp is on screen.

1. In AmazWatch, tap **Save and open Zepp**.
2. In Zepp, open your profile, your watch, Developer Mode, then + and Scan.
3. Tap the gallery button and pick the newest picture.

The first time, turn on Developer Mode: Zepp > profile > Settings > About, tap the logo seven times.

Other tools install over plain local addresses this way, but it has not been confirmed on every Zepp version.
If Zepp refuses it, **Use online link** uploads the face to tmpfile.link, which deletes it after about a week.

### Gadgetbridge (no upload)

Gadgetbridge sends `device.zip` over Bluetooth itself. It replaces the Zepp app rather than running beside
it, and needs the watch's auth key, which is created when the watch is first paired with Zepp.

## Gallery

The app reads `gallery/catalog.json` from `main` and downloads previews and faces from the same folder, so a
face added there shows up without a new build of the app. Each download is checked against the catalog's SHA-256.

`gallery/build.py` builds every face from its author's own source at the commit pinned in `gallery/sources.json`
and keeps those that Zepp's tool offers for the GTR 4. To add a maker, add an entry there and run the script
with the repository's name to build only that one.

Rules for a new source:

- The maker published the face under a licence that allows sharing (GPL-3.0 and MIT so far). The licence texts are
  in `gallery/licenses`, and each face links to its source.
- It is the maker's own work. Collections of faces copied from the Zepp store do not qualify, whatever licence
  the collection shows.
- Not copied from amazfitwatchfaces.com: its terms forbid automated downloading in bulk without permission, and each
  face belongs to its uploader.

A face made for another watch with the same round 466 x 466 screen can be built for the GTR 4 with `"add_gtr_4": true`
in its entry, if its licence allows changes and it needs no newer Zepp OS than the GTR 4 has (API level 3.5 in the
build tool). Faces drawn in fixed positions for 480 x 480 screens end up off centre, so they are left out.

GitHub was searched for further makers on 2026-12-28, about 680 repositories. Most of the rest have no licence, are for
other screens, or copy brands or other makers' faces.

`gallery/links.json` lists faces that stay on amazfitwatchfaces.com. It holds names and addresses only. The phone
downloads a face when its user taps it, and reads a face's page for its picture when its tile is on screen, one page
at a time. Nothing from that site is stored here.

## Downloaded faces

**Install a downloaded face** (under **More** in the gallery, in My Faces and in the menu) takes a zip from any site, or the folder it was extracted to (the one with `app.json`),
and opens the usual install screen. A zip can also be opened or shared to AmazWatch from a file manager.

## Check when firmware changes

| Value | Where | Now |
| --- | --- | --- |
| Screen and preview size | `DeviceSpec` | 466 and 314 |
| `deviceSource` ids | `DeviceSpec` | 3 ids |
| Bluetooth name | `DeviceSpec` | Contains "GTR 4" |
| API level of generated faces | `DeviceSpec` | 1.0 |
| Image format | `TgaEncoder` | `premultipliedImages`: chip family "NXP" |
| Always-on constant | `WatchfaceProjectGenerator.faceBody` | `ONAL_AOD`, falling back to `ONLY_AOD` |

Device list: https://docs.zepp.com/docs/reference/related-resources/device-list/

## Security

- No key, token or password is stored in this repository or in the app. An AI key typed into the app stays in
  memory until it closes.
- The local link listens on the phone's own loopback address, so other devices cannot reach it.
- The online link is optional. Anyone who has it can download the face until it expires after about a week.
- Pull requests do not trigger builds. The job that runs project code has read-only access; a separate job
  publishes. Actions are pinned to exact commits and the Gradle download is checked against a fixed hash.
- Set the `SIGNING_KEY_BASE64` and `SIGNING_PASSWORD` secrets (PKCS12, alias `amazwatch`) so Android only
  accepts updates signed with your key.
