# AmazWatch

Turns a screenshot into an installable watch face for the **Amazfit GTR 4**.

Choose a screenshot, fit it to the circle, correct the detected parts, build, install.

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
  Settings (the gear at the top of the app) shows the installed build number, which matches the release name.
- **Android Studio:** open the folder and press Run.

## Architecture

```mermaid
flowchart LR
  subgraph app [app - Android]
    UI[Compose screens] --> VM[FaceViewModel]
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
```

| Need | Choice | Why |
| --- | --- | --- |
| UI | Jetpack Compose, one ViewModel, StateFlow | Three screens and one state object |
| Text detection | ML Kit (bundled) | Offline |
| Hand detection | Own Kotlin code | Uses clock geometry; OpenCV would add tens of MB |
| Hard dials | Vision model, optional, your API key | Copes with textures and sub-dials |
| Network | HttpURLConnection, a small ServerSocket server | Two requests in the whole app, so Retrofit is not worth it |
| Storage | None yet | Add Room when you want a library of saved faces |

## Corrections to the original brief

- Watch faces use `watchface/index.js`. `page/index.js` is for mini apps.
- The watch does not read PNG. Assets keep the `.png` name but hold a TGA variant (`TgaEncoder`).
- The container is `.zab` > `.zpk` > `device.zip`. Zepp's QR install takes the `.zpk`.
- `hmUI` is a global only at API level 1. The watch supports API 3.5, but the generated faces target
  1.0 so that the phone does not need a JavaScript bundler.

## Pipeline

1. **Crop.** Pan, zoom and rotate under a round window, then render at 466 x 466.
2. **Detect.** ML Kit reads text; `TextClassifier` decides what each piece means. `HandDetector`
   compares each ring of the dial with its median colour, then picks the hour and minute hands that
   agree with each other.
3. **Correct.** Drag boxes and hand tips. Bare numbers are guesses: 72 could be heart rate or anything else.
4. **Clean.** Pixels under hands are filled from the same ring, so tick tracks survive. Text boxes get
   a smooth fill, which blurs any texture behind them.
5. **Make assets.** Hands are lifted from the picture or redrawn. Digits are always redrawn in the
   closest phone font, because a screenshot shows only a few of the ten digits.
6. **Generate and package.**

Known limits: busy dials with sub-dials confuse the on-device hand detection; photos taken at an angle
are not straightened; sub-dial hands, progress arcs, seconds and AM/PM are not generated; text always
follows a straight line. Digital time follows the watch's 12/24-hour setting, but no AM/PM mark is drawn.

## Installing

### Zepp app (keeps your normal setup)

Zepp Developer Mode reads a QR code such as `zpkd1://host/path/face.zpk` and downloads that file. The app
offers the face on `127.0.0.1` with `FaceServer`, so Zepp fetches it from the same phone and nothing is
uploaded. A foreground service keeps that link alive for 20 minutes while Zepp is on screen.

1. In AmazWatch, tap **Save QR code and open Zepp**.
2. In Zepp, open your profile, your watch, Developer Mode, then + and Scan.
3. Tap the gallery button and pick the newest picture.

The first time, turn on Developer Mode: Zepp > profile > Settings > About, tap the logo seven times.

Other tools install over plain local addresses this way, but it has not been confirmed on every Zepp version.
If Zepp refuses it, **Use an online link instead** uploads the face to tmpfile.link, which deletes it after about a week.

### Gadgetbridge (no upload)

Gadgetbridge sends `device.zip` over Bluetooth itself. It replaces the Zepp app rather than running beside
it, and needs the watch's auth key, which is created when the watch is first paired with Zepp.

## Direct Bluetooth: what it would take

Not included. Outline, from reading the open-source Gadgetbridge code:

```mermaid
sequenceDiagram
  participant P as Phone
  participant W as Watch
  P->>W: connect, discover services, raise MTU, enable notifications
  P->>W: auth 0x04 + 48-byte ECDH public key (curve B-163)
  W->>P: 16-byte random + watch public key
  Note over P: session key = shared secret bytes 8..23 XOR auth key
  P->>W: auth 0x05 + random encrypted with auth key + random encrypted with session key
  W->>P: success (0x25 = wrong key)
  P->>W: firmware channel: request parameters
  W->>P: chunk size
  P->>W: type = watchface, size, CRC32, chunk size
  loop until every byte is acknowledged
    P->>W: data packets of MTU - 3 bytes
    W->>P: offset received
  end
  P->>W: complete, then finalize
```

- Android cannot do B-163 out of the box; it needs a small binary-field implementation.
- Only one app can hold the authenticated session, so Zepp must be disconnected first.
- Gadgetbridge lists some newer watches as using Bluetooth Classic for transfers. The BLE
  sequence above comes from a December 2024 copy of its code, so confirm it against current code first.
- Gadgetbridge is AGPL. Copying its code would put this app under the AGPL too.

## Check when firmware changes

| Value | Where | Now |
| --- | --- | --- |
| Screen and preview size | `DeviceSpec` | 466 and 314 |
| `deviceSource` ids | `DeviceSpec` | 3 ids |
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
