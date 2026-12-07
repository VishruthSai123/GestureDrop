# GestureDrop — Hackathon Presentation Kit

This is the stage pack for demoing GestureDrop: the pitch, a timed live demo, a slide outline, pre-flight
checks, and answers to the questions judges usually ask.

---

## The one-liner

> **GestureDrop is a touchless, peer-to-peer file transfer app: pick a file, make a fist, and it lands
> on the phone in front of you — encrypted in transit, completely offline.**

## 30-second pitch

> Sharing a file between two phones still feels like filling out a form. Open the share sheet, wait for
> devices, tap accept, hope the cloud is fast enough.
>
> GestureDrop makes the phone itself the interface. I choose a file, make a fist toward the front camera,
> and the file appears on the other phone. No pairing. No account. No internet. The hand tracking runs
> entirely on-device with MediaPipe, the transfer goes directly over Nearby Connections, and the file is
> encrypted with a fresh ECDH-derived AES-256 key.
>
> The phone stops being a menu. It becomes the gesture.

## 3-minute narrative

| Time | Beat | What to say |
| :--- | :--- | :--- |
| 0:00 | Hook | "How do you hand someone a photo? You just hand it to them. How do you send it to their phone? You open a menu." |
| 0:20 | Problem | Pairing, prompts and uploads break the moment. Nearby sharing is better, but still a stack of UI. |
| 0:40 | Insight | Intent is physical. A grab already means "take this". An open palm already means "give it here". |
| 1:00 | Demo | Run the 60-second live demo below. Let the two phones do the talking. |
| 1:45 | How | 21 landmarks → custom features → temporal filter → gesture event. ECDH key exchange → AES-GCM stream over Nearby Connections. |
| 2:20 | Why it matters | Works offline, no cloud, no accounts. Useful in classrooms, events, field work, and anywhere the network is bad. |
| 2:40 | Close | "The best interface is the one you already know how to use: your hand." |

---

## 60-second live demo

### Setup on stage

- **Phone A** (receiver) on the left, screen visible to the audience.
- **Phone B** (sender) on the right, screen visible to the audience.
- Both phones open on the GestureDrop home screen, unlocked, brightness at maximum.
- A small test image is already in Downloads (for example `demo.png`).
- Optional: mirror both screens to the projector with `scrcpy` so the audience can see the gesture states.

### Script

| Time | Action | Say |
| :--- | :--- | :--- |
| 0:00 | Hold up both phones. | "Two phones. No apps open, no internet." |
| 0:08 | Tap **Receive** on Phone A. | "The receiver opens a local, encrypted door." |
| 0:15 | Tap **Send → Select File** on Phone B and pick the image. | "The sender picks something up." |
| 0:25 | Wait for **Make a Fist**. | "They are connected. The keys are already exchanged." |
| 0:30 | Hold a **closed fist** toward Phone B's front camera for about half a second. | "I pick it up…" |
| 0:36 | Show the transfer state, then Phone A's **Incoming File** screen. | "…and it is moving, encrypted, phone to phone." |
| 0:44 | Hold an **open palm** toward Phone A's camera for about half a second. | "I open my hand…" |
| 0:50 | Show **Received** on Phone A and **Delivered** on Phone B. | "…and it is there. No pairing, no cloud, no upload." |
| 0:57 | Pause. | "That is GestureDrop." |

### Gesture cues

- Keep the hand fully inside the front camera's field of view, about 30–60 cm away.
- Hold the gesture for roughly **0.5 seconds**; the UI needs a few stable frames.
- Fist: fingers curled, thumb folded across the palm.
- Open palm: fingers spread, thumb extended, palm facing the camera.
- Avoid strong backlighting. Face a window or a light, not a bright screen behind you.

---

## Pre-flight checklist

### The day before

- [ ] Install the same build on both demo phones.
- [ ] Complete one full transfer on those exact phones.
- [ ] Charge both phones and disable battery saver.
- [ ] Clean up old files in `Downloads/GestureDrop` and `Pictures/GestureDrop`.
- [ ] Record a 20–30 second screen capture of a successful transfer as a fallback.
- [ ] Copy the fallback video and screenshots to the presentation laptop.

### 10 minutes before

- [ ] Both phones unlocked, auto-rotate off, brightness max.
- [ ] Camera, Nearby devices, Bluetooth and media permissions already granted.
- [ ] Close other camera apps and video calls.
- [ ] Put both phones on stands; check the front camera view and lighting.
- [ ] Test one transfer with a small file.
- [ ] Put the demo file back in Downloads and reset both apps to the home screen.
- [ ] Optional: start `scrcpy` mirrors and confirm the projector shows both screens.

### If the demo fails

Stay calm and narrate what should have happened. Then switch to the recorded run:

> "Live hardware, live demo gods. Here is the exact same flow from the rehearsal."

The README's UI previews and the recorded clip keep the story intact. Do not debug on stage for more than
a few seconds.

---

## Slide outline (5 slides)

### 1. Title

- **GestureDrop**
- "Grab a file in the air. Drop it on another phone."
- One screenshot of the sender's **Make a Fist** state and the receiver's **Incoming File** state.
- Your name, GitHub handle.

### 2. The friction

- The current ritual: share sheet → device list → accept → wait.
- The moment is already physical; the UI is not.
- The gap: no account, no cloud, no pairing, no touch after intent.

### 3. The demo

- Three frames, left to right: **Pick a file → Make a fist → Open your hand**.
- One sentence per frame.
- If the live demo works, this slide is only a backdrop.

### 4. How it works

- On-device vision: CameraX → MediaPipe 21 landmarks → custom features → temporal filter → gesture event.
- Transport: Nearby Connections, `P2P_POINT_TO_POINT`.
- Security: ephemeral ECDH P-256 → SHA-256 → AES-256-GCM per 64 KB chunk.
- Streaming architecture keeps memory flat for large files.

### 5. Why now / what's next

- Works offline, no accounts, no analytics, no cloud.
- Roadmap: authenticated key exchange, multi-file queue, resume, iOS.
- Closing line: **"The best interface is the one you already know how to use: your hand."**
- Repo QR code and GitHub URL.

---

## Judges' Q&A

**Is this just a hand-gesture demo?**
No. The gesture is the trigger for a complete transfer path: discovery, ECDH key exchange, AES-GCM
encryption, streamed payload, MediaStore save, and an acknowledgement. It moves a real file.

**Why not AirDrop / Quick Share?**
Those are excellent when both devices and platforms line up. GestureDrop explores a different interaction:
no share sheet, no device picker, no platform lock-in for the transport, and a spatial metaphor that works
offline. The gesture is the confirmation.

**How accurate is the gesture recognition?**
The app uses MediaPipe's 21-landmark model, a custom weighted classifier, a 15-frame moving average, and
hysteresis so one noisy frame cannot fire an event. It is tuned for a clear fist and open palm. Lighting and
hand size are the main variables; personalization is on the roadmap.

**Is it actually secure?**
The file bytes are encrypted with AES-256-GCM under a fresh ECDH P-256 session key. Camera frames never
leave the device, and the app has no internet permission. The honest caveat: the current build auto-accepts
the peer and does not authenticate the public key out-of-band, so an active local man-in-the-middle is not
fully excluded. Authenticated key exchange is the next security milestone.

**Does it work without internet?**
Yes. Nearby Connections uses Bluetooth and Wi-Fi Direct-style local transport. Both phones still need Google
Play services, but the transfer itself does not use a server or the internet.

**What happens to the camera feed?**
It is analyzed in memory to produce landmarks and then discarded. There is no preview recording, no upload,
and no camera frame stored anywhere.

**Why Android only?**
The prototype uses Android's CameraX, MediaPipe Tasks, and Nearby Connections. The interaction and protocol
port cleanly; iOS is a natural next step but not part of this build.

**What was the hardest part?**
Making a gesture feel reliable without making it sluggish: classifier thresholds, temporal smoothing and
hysteresis all pull against each other. The second hard part was streaming an encrypted payload reliably
while keeping the UI responsive and the receiver's save path correct across Android versions.

**What is custom versus library code?**
MediaPipe supplies the hand landmarks, Nearby Connections supplies the radio transport, and Jetpack Compose
supplies the UI toolkit. The feature extraction, gesture classifier, temporal state machine, transfer
protocol, crypto integration, and the entire product flow are custom.

**What would you build next?**
Authenticated pairing, transfer progress and resume, a multi-file queue, and more intents — pinch to select,
swipe to cancel, two hands to send a batch.

**How big is the model?**
The bundled `hand_landmarker.task` is about 7.8 MB. Everything runs locally on the phone.

---

## Closing line

> **"We did not add another sharing app. We removed the interface. Pick up the file, drop it on the phone
> in front of you."**

Then point to the repo:

**github.com/VishruthSai123/GestureDrop**
