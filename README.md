# Lyrics Overlay (Gunga Lyrics) 5.1

Floating lyrics window for whatever song is playing.

## What is new in 5.1
- New Liquid Glass engine: AGSL RuntimeShader lens refraction (rounded-rect bevel,
  UV displacement, 5-tap blur, chromatic dispersion, Fresnel rim, adaptive tint,
  sheen and press glow) on capable Android 13+ GPUs. Android 12 and weaker GPUs
  (for example Galaxy F22 / Mali-G52) use a layered frosted glass fallback that
  keeps the glass look without shader compilation risk.
- Cinematic dual-tone liquid-velvet background rendered by a GPU GLSL shader
  with a mathematically seamless periodic loop. Two independent colors
  (defaults #8B1028 crimson and #123D2B forest) can be picked freely, update
  live with smooth interpolation, reset to default, and persist.
- Apple-style liquid glass seek slider in the overlay bottom island: spring
  thumb lift, stretch with acceleration, rubber-band ends, live preview seek,
  committed seek on release, synchronized external playback progress.
- Refresh-rate-aware animation (60/90/120 Hz) with Option "Performance mode".
- Renderer capability detection (API level, GPU, GLES, RAM class, AGSL probe)
  with FULL / MEDIUM / LITE tiers.

## Get the APK from GitHub
1. Push this folder to a GitHub repository (keep the hidden `.github` folder).
2. Open the repo's **Actions** tab, pick **Build APK**, and wait for the green check.
3. Open that run and download **GungaLyrics-APKs** from the Artifacts section.
   It contains `GungaLyrics-5.1-debug.apk` (and `GungaLyrics-5.1-release.apk`
   when signing secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
   `KEY_PASSWORD` are configured).
4. If the build fails, the workflow fails and shows the error. It never reports
   a false success.

## Install
1. Open the APK on your phone and allow installs from this source.
2. Open Lyrics Overlay. Tap "Allow notification access" and "Allow display over other apps".
3. Play music in a player that shows media controls in the notification shade.
