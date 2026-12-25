<p align="center">
  <img src="docs/banner.svg" alt="Less Manager" width="100%">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-11%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 11+">
  <img src="https://img.shields.io/badge/Java-17-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 17">
  <img src="https://img.shields.io/badge/Material-3-6750A4?style=for-the-badge&logo=materialdesign&logoColor=white" alt="Material 3">
  <img src="https://img.shields.io/badge/status-early-orange?style=for-the-badge" alt="Early version">
</p>

<p align="center">
  A dual-pane file manager for Android with archive browsing, editors, a music player and a terminal.
</p>

<p align="center">
  <a href="#features">Features</a> · <a href="#build">Build</a> · <a href="#usage">Usage</a> · <a href="#limitations">Limitations</a>
</p>

---

## Features

| Area | What you get |
|---|---|
| **Files** | Two panes, history, search with live results, copy, move, rename, delete, pinned files, optional root mode |
| **Archives** | Browse ZIP, APK, JAR, APKS, XAPK and RAR4 like folders, extract, compress to ZIP |
| **Editor** | Syntax highlighting, undo and redo, unsaved-changes warning |
| **Android tools** | Binary XML decoding, DEX class list, DEX and ARSC string editing, checksum repair, APK signing |
| **Media** | Music player with lyrics, image viewer with cropping, video, SVG, font and HTML preview |
| **Terminal** | Persistent shell session with an extra keys row |
| **Look** | Light, dark and system themes, Monet and accent palettes, adjustable font size |

## Build

### GitHub Actions

1. Push the project, including the `.github` folder.
2. Open **Actions → APK → Run workflow**.
3. Download the `TwinFiles-apk` artifact.

### Local

Requires JDK 17, Android SDK 35 and Gradle 8.9.

```sh
gradle assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`

## Usage

| Action | Result |
|---|---|
| Tap a folder or archive | Open it |
| Tap a file | Open it in the matching viewer or editor |
| Long-press | File actions |
| Back gesture | Previous folder |
| **Sync** button | Show the current folder in the other pane |

The app asks for **All files access** on first launch.

## Limitations

- RAR5 archives are not supported.
- Files opened from an archive are copies; changes are not written back.
- The terminal has no PTY, so full-screen programs such as `vim` or `top` do not work interactively.
- DEX editing is limited to same-length ASCII strings. There is no smali editor.

> [!WARNING]
> Root mode can change system files and there is no recycle bin. A wrong change may stop the device from booting. Back up your data first.
