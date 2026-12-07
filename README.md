<p align="center">
  <img src="docs/banner.svg" alt="GestureDrop — grab a file in the air, drop it on another phone" width="100%" />
</p>

<p align="center">
  <b>Touchless, peer-to-peer file transfer for Android.</b><br/>
  Pick a file. Make a fist. It lands on the phone in front of you — encrypted the whole way.
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white" />
  <img alt="Jetpack Compose" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" />
  <img alt="MediaPipe" src="https://img.shields.io/badge/MediaPipe-Hand%20Landmarker-0097A7" />
  <img alt="License" src="https://img.shields.io/badge/License-MIT-818CF8" />
  <img alt="Status" src="https://img.shields.io/badge/status-hackathon%20build-A78BFA" />
</p>

<p align="center">
  <img src="docs/screens/home.png" alt="GestureDrop home screen" width="190" />
  &nbsp;
  <img src="docs/screens/send.png" alt="Select a file to send" width="190" />
  &nbsp;
  <img src="docs/screens/grab.png" alt="Make a fist to send" width="190" />
  &nbsp;
  <img src="docs/screens/open.png" alt="Open your hand to receive" width="190" />
</p>

<p align="center">
  <sub><b>Home</b> &nbsp;→&nbsp; <b>Pick a file</b> &nbsp;→&nbsp; <b>Grab to send</b> &nbsp;→&nbsp; <b>Open to receive</b></sub>
</p>

---

> **The 20-second pitch**
>
> Every file transfer starts with the same ritual: open a share sheet, find a device, wait, accept a prompt.
> GestureDrop replaces that ritual with your hand. Pick a file, make a fist toward the front camera, and the
> file appears on the other phone — encrypted in transit, peer-to-peer, and completely offline. The phone
> stops being a menu. It becomes the gesture.

## The problem

Sharing a file between two phones should feel as immediate as handing something to someone. Instead it
usually means accounts, pairing screens, trust prompts, or a round trip through the cloud. Even the best
"nearby" flows still ask you to tap through a stack of UI at the exact moment you want to be present with
the person in front of you.

GestureDrop explores a smaller, more human interaction:

- **The file is the object.** You pick it up and drop it.
- **The gesture is the confirmation.** No extra "send?" dialog after intent is already clear.
- **The link is local.** No upload, no account, no internet dependency.
- **The data stays private.** Camera frames are processed on-device; file bytes are encrypted in transit.

## How it works

1. **The receiver opens the door.** Tap **Receive**. The phone advertises a Nearby Connections endpoint and
   starts watching for an open palm.
2. **The sender picks something up.** Tap **Send**, choose any file, and the phone discovers the receiver.
   The devices connect and exchange ephemeral ECDH public keys before any file data moves.
3. **Grab to send. Open to receive.** A closed fist on the sender triggers encryption and a streamed
   transfer. An open palm on the receiver finalizes it, decrypts it, and saves it to the gallery or
   Downloads. The sender gets a delivery acknowledgement.

Once the file is selected, **neither phone is touched again**. The gesture is the interface.

| Role | Gesture | Result |
| :--- | :--- | :--- |
| Sender | Closed fist (grab) | Encrypt and send the selected file |
| Receiver | Open palm (release) | Decrypt the authenticated stream and save the file |

## Highlights

- **Touchless intent.** MediaPipe Hand Landmarker tracks 21 hand landmarks from the front camera, entirely
  on-device.
- **A gesture model built for this app.** Custom features — finger curl, hand compactness, fingertip cluster
  density, thumb opposition — feed a weighted classifier with temporal smoothing and hysteresis.
- **Peer-to-peer by default.** Google Nearby Connections handles discovery and transport over Bluetooth and
  Wi-Fi. It works without a router, an account, or an internet connection.
- **Encrypted before it leaves the phone.** A fresh ECDH P-256 key pair per session derives an AES-256 key;
  every chunk is sealed with AES-GCM.
- **Streaming, not buffering.** Files are encrypted and transferred in 64 KB chunks, so large files do not
  need to fit in memory.
- **A small, readable Android stack.** Kotlin, Jetpack Compose, CameraX, MediaPipe, and Nearby Connections —
  no custom hardware and no backend to operate.
- **Designed to disappear.** A dark, minimal Compose UI with pulsing status rings and a single clear next
  action at every step.

## Under the hood

### Gesture pipeline

```mermaid
flowchart LR
    A["CameraX<br/>front camera"] --> B["MediaPipe<br/>Hand Landmarker"]
    B --> C["EMA smoothing<br/>21 landmarks"]
    C --> D["Feature extraction<br/>curl · density · compactness"]
    D --> E["Weighted classifier<br/>grab / release score"]
    E --> F["15-frame average<br/>+ hysteresis"]
    F --> G{"Gesture<br/>confirmed?"}
    G -->|"fist"| H["GRAB_DETECTED"]
    G -->|"open palm"| I["RELEASE_DETECTED"]
```

**At a glance**

| Component | Implementation |
| :--- | :--- |
| Hand model | MediaPipe Hand Landmarker, 1 hand, LIVE_STREAM, 21 landmarks |
| Camera | CameraX front camera, 1280×720 analysis, `KEEP_ONLY_LATEST` |
| Smoothing | Exponential moving average, α = 0.4 |
| Grab features | Finger curl (40%), tip compactness (30%), hand compactness (20%), thumb opposition (10%) |
| Release features | Finger extension (40%), hand expansion (30%), tip spread (20%), thumb extension (10%) |
| Temporal filter | 15-frame moving average |
| Hysteresis | Grab: on at 0.50 / off at 0.35 · Release: on at 0.92 / off at 0.70 |
| Events | `HAND_DETECTED`, `HAND_LOST`, `GRAB_DETECTED`, `RELEASE_DETECTED` |

The recognition engine also runs a small state machine — `SEARCHING → TRACKING → STABLE →
GESTURE_CANDIDATE → GESTURE_CONFIRMED` — so a single noisy frame cannot trigger a transfer.

### Secure transfer protocol

```mermaid
sequenceDiagram
    autonumber
    participant S as Sender
    participant N as Nearby Connections
    participant R as Receiver

    R->>N: Advertise as "Receiver"
    S->>N: Discover and connect
    N-->>S: Connected
    N-->>R: Connected
    R->>S: ECDH public key (P-256)
    S->>R: ECDH public key (P-256)
    Note over S,R: ECDH + SHA-256 → shared AES-256 key
    S->>R: Encrypted metadata (name, size)
    R->>S: META_ACK
    S->>R: Encrypted stream (64 KB chunks)
    R->>R: Decrypt and save to MediaStore
    R->>S: ACK
    S->>S: Delivered
```

### System architecture

```mermaid
flowchart TB
    subgraph SENDER["Sender device"]
        SC["CameraX"] --> SM["MediaPipe Hand Landmarker"]
        SM --> SG["Gesture engine"]
        SG --> SVM["SenderViewModel"]
        SVM --> ENC["AES-256-GCM"]
    end

    subgraph LINK["Local peer-to-peer link"]
        NC["Nearby Connections<br/>P2P_POINT_TO_POINT"]
    end

    subgraph RECEIVER["Receiver device"]
        RC["CameraX"] --> RM["MediaPipe Hand Landmarker"]
        RM --> RG["Gesture engine"]
        RG --> RVM["ReceiverViewModel"]
        RVM --> DEC["AES-256-GCM"]
        RVM --> STORE["MediaStore<br/>Pictures / Downloads"]
    end

    ENC -- "ciphertext + IV" --> NC
    NC -- "ciphertext + IV" --> DEC
```

## Tech stack

| Layer | Technology |
| :--- | :--- |
| Language & UI | Kotlin 2.2, Jetpack Compose, Material 3, Navigation Compose, Coil |
| On-device vision | CameraX 1.3, MediaPipe Tasks Vision 0.10.14 (Hand Landmarker) |
| Gesture logic | Custom feature extractor, weighted classifier, temporal filter, state machine |
| Transport | Google Play Services Nearby Connections 19.0 (`P2P_POINT_TO_POINT`) |
| Cryptography | ECDH P-256, SHA-256 key derivation, AES-256-GCM (`javax.crypto`) |
| Storage | MediaStore on Android 10+; scoped public directories below that |
| Build | AGP 9.3.1, Gradle 9.5, Compose BOM 2026.02.01, minSdk 24, targetSdk 37 |

## Getting started

### Requirements

- Android Studio with Android SDK 37 installed
- JDK 17 or newer
- **Two physical Android devices** (Android 7.0 / API 24+) with cameras, Bluetooth and Wi-Fi.
  Google Play services is required for Nearby Connections.
- An emulator can render the UI, but real camera input and Nearby discovery need physical hardware for a
  real transfer.

### Build and run

```bash
git clone https://github.com/VishruthSai123/GestureDrop.git
cd GestureDrop
./gradlew assembleDebug   # Windows: .\gradlew.bat assembleDebug
```

Or open the project in Android Studio, let Gradle sync, and run the `app` configuration on both phones.
The debug APK is also written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

On first launch, grant **Camera**, **Nearby devices / Bluetooth**, **Location** (needed for Bluetooth
discovery on older Android versions), and **Photos / media** access when prompted. Both phones must be
unlocked and have the app open.

### Run the demo

1. On **Phone A**, tap **Receive**. It will advertise and show *Waiting*.
2. On **Phone B**, tap **Send**, then **Select File**, and choose any file.
3. Hold a **closed fist** in front of Phone B's front camera for about half a second.
4. Watch the transfer complete, then hold an **open palm** in front of Phone A's camera for about half a
   second.
5. The file is saved under `Pictures/GestureDrop` (images and videos) or `Downloads/GestureDrop`
   (everything else).

### Permissions and why they exist

| Permission | Purpose |
| :--- | :--- |
| Camera | On-device hand landmark tracking. Frames are never saved or uploaded. |
| Bluetooth scan / connect / advertise | Nearby Connections discovery and transport |
| Location (Android ≤ 11) | Required by the platform for Bluetooth discovery on older versions; the app still requests it for compatibility |
| Nearby Wi-Fi devices (Android 13+) | Wi-Fi transport used by Nearby Connections |
| Photos / media (Android 13+) | Reading the file you choose to send |

Read media access is only used to open the file the user selects. The app has no internet permission and
no analytics SDK.

## Project structure

```text
GestureDrop/
├── app/src/main/
│   ├── assets/hand_landmarker.task        # MediaPipe hand model
│   ├── java/com/vishruth/gesturedrop/
│   │   ├── domain/
│   │   │   ├── crypto/CryptoManager.kt     # ECDH + AES-GCM session crypto
│   │   │   ├── gesture/                    # landmarks → features → gestures
│   │   │   └── nearby/NearbyTransferManager.kt
│   │   ├── presentation/
│   │   │   ├── SenderScreen.kt
│   │   │   ├── SenderViewModel.kt
│   │   │   ├── ReceiverScreen.kt
│   │   │   ├── ReceiverViewModel.kt
│   │   │   ├── components/                 # pulsing status rings
│   │   │   └── theme/                      # color, type, shapes
│   │   └── MainActivity.kt                 # navigation + permissions
│   └── res/                                # launcher icon, strings, themes
├── docs/
│   ├── banner.svg
│   ├── screens/                            # UI previews
│   └── DEMO.md                             # hackathon pitch + stage script
├── gradle/libs.versions.toml
├── build.gradle.kts
└── README.md
```

## Privacy and security

- **On-device vision.** Camera frames are converted to landmarks in memory and discarded. No camera frame
  ever leaves the phone.
- **No cloud, no account.** The app has no backend and does not request internet access.
- **Ephemeral keys.** Each session generates a fresh ECDH P-256 key pair. The raw shared secret is hashed
  with SHA-256 to produce the AES-256 session key.
- **Authenticated encryption.** Each 64 KB chunk is encrypted with AES-GCM using a random 12-byte IV and a
  128-bit authentication tag. The IV travels with the chunk; tampering causes decryption to fail.
- **Disk-backed streaming.** Ciphertext is written to a temporary cache file and streamed over Nearby
  Connections, so memory stays flat for large files. The receiver writes the incoming stream to a temporary
  file, decrypts into MediaStore, and the temporary files are deleted after the session.

**Known limitation:** the current build auto-accepts Nearby connections and does not yet authenticate the
peer's public key out-of-band. Encryption protects the bytes on the link, but an active man-in-the-middle
on the local network is not fully excluded. A production build should add an authenticated key exchange
(for example, a short-code fingerprint or QR confirmation) and an explicit accept step.

## Hackathon kit

The full presentation pack lives in **[docs/DEMO.md](docs/DEMO.md)**: a 30-second pitch, a timed 60-second
stage demo, a 5-slide outline, pre-flight checklist, and answers to the questions judges usually ask.

**Demo in one line:** *"I pick up a file with my hand and drop it on the phone in front of me — no pairing,
no cloud, no upload."*

**Why it is different**

- The gesture is not a gimmick: it replaces the confirmation step and keeps both people in the moment.
- The entire pipeline is native Android — on-device vision, a custom classifier, peer-to-peer transport,
  and real cryptography.
- It works with no internet, which makes it useful in classrooms, events, field work, and dead zones.
- It is built on a small, inspectable codebase that can grow into a real product.

## Roadmap

- [ ] Authenticated key exchange (QR / short-code fingerprint) and explicit peer consent
- [ ] Transfer progress, speed and ETA in the UI
- [ ] Multi-file queue, folders and drag-to-cancel
- [ ] Resume interrupted transfers
- [ ] Personal gesture calibration and additional intents (pinch, swipe, two-hand)
- [ ] iOS client and a cross-platform transfer protocol
- [ ] Accessibility fallback (voice / large-button mode)

## Contributing

Issues and pull requests are welcome. If you are changing the gesture pipeline, include before/after
thresholds and test on a physical device in different lighting. If you are changing the transport or crypto
path, describe the threat model and the failure behavior in the PR.

## Author

Built by **[Vishruth Sai](https://github.com/VishruthSai123)**.

## Acknowledgments

- [MediaPipe](https://developers.google.com/mediapipe) for the on-device Hand Landmarker
- [CameraX](https://developer.android.com/media/camera/camerax) for the camera pipeline
- [Nearby Connections](https://developers.google.com/nearby/connections/overview) for local transport
- [Jetpack Compose](https://developer.android.com/compose) for the UI toolkit

## License

Released under the [MIT License](LICENSE).
