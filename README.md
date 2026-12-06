# Buzz Voice

Experimental Android app that makes the **vibration motor** speak text. No root needed.
Built for Galaxy S24 Ultra (Android 13+).

## Two methods

| Method | How | Limit |
|---|---|---|
| **Motor direct** | Text → speech (TTS) → pitch + loudness every 10 ms → square-wave vibration pattern | Android's Vibrator API only takes 1 ms steps, so ~500 Hz max (the MacBook hack runs at 4000 Hz). Sounds like a robotic buzz that follows the voice. |
| **Audio‑haptic** | Plays the speech through Android's `HapticGenerator`, which feeds the audio signal straight to the motor driver | Works only if the phone supports audio‑coupled haptics (the app tells you). Can be closer to real sound. |

Styles for Motor direct: **Pitch** (follows voice pitch), **Bright** (follows the dominant frequency), **Envelope** (loudness only).

## Build the APK (no computer needed)

1. Create a new GitHub repo and upload everything in this folder (keep the `.github` folder).
2. GitHub Actions builds automatically. Open **Releases** and download `BuzzVoice.apk` on your phone.
3. Install it (allow "Install unknown apps" for your browser).

## Tips

- Phone face‑down on a hard table or a box = much louder.
- Max out every slider in Settings › Sounds and vibration › Vibration intensity.
- Press **Test tone** first to hear what the motor can do.
