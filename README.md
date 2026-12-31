# FouMacro mini

Native **Kotlin + C++20 NDK Vulkan 1.1** Android companion app for [FouMacro](https://github.com/AnemoSkye/FouMacro).

## Features (FouMacro mini 1.2)
- **Custom Vulkan 1.1 Biome Shaders** — Procedural Northern Lights (**Aurora**), raining binary (**Cyberspace**), relativistic black hole (**Singularity**), pastel pink-to-white **Dreamspace**, emerald canopy god-rays (**Lost Forest**), and golden cathedral sunbeams (**Radiant Forest**).
- **Battery & Thermal Saver** — Toggle **Weather animations** off in Settings to show clean static gradients and throttle idle GPU/CPU rendering (wakes instantly on touch/scroll).
- **Real-Time Clock & Anti-Jump Durations** — Advances Sol's RNG time smoothly at `5 min / real second` from the last OCR anchor and eliminates polling jumps on session, working, and biome timers.
- **Sequenced Weather Transitions** — Smooth 4-stage biome transitions: previous clouds and particles fade out, sky gradient morphs cleanly in CIE L\*a\*b\*, and the next biome's clouds and particles fade in.
- **Live Vulkan 1.1 Weather Engine** — 6-way lightmap volumetric clouds, real-time sky palettes in CIE L\*a\*b\*, sun/moon horizon-to-horizon orbital arcs, optical rotating lens flare & rays, rain splashes, snow, wind ribbons, and custom shader biomes (Hell, Starfall, Corruption, Heaven, Null, Glitched).
- **Real-Time Day/Night Cycle** — Follows local real-world time on the setup screen and syncs smoothly with Sol's RNG's in-game clock when paired.
- **Liquid Glass Typography & Frosted UI** — Resizable `SFProTall` vector stem-morphed hero clock with optical refraction, clean frosted glass cards, progressive edge blur gradient, and authentic rubber-band spring scrolling.
- **Customizable Lock Screen Widgets** — 17 report-backed widgets (`1×1`, `2×1`, `4×1`) with drag-and-drop reordering and Customize Mode.
- **QR & Manual Pairing** — Connect to your Windows PC over HTTPS tunnel or local LAN using Camera2 + ZXing QR scanning or inline manual pairing.
- **Remote Macro Control** — Start, pause, resume, terminate, quick presets, live session stats, and 24 synced settings toggles.

## Build
Requires Android SDK 35, NDK `27.2.12479018`, and CMake `3.31.6` (`arm64-v8a`, `minSdk 28`).

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleRelease --no-daemon --max-workers=1 --console=plain
```

## Releases
Download the latest APK from [GitHub Releases](https://github.com/AnemoSkye/FouMacro-mini/releases).
