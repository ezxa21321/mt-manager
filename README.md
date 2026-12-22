# Less Manager

A two-pane file manager for Android, written in Java with Material 3 and dynamic colors. Inspired by dual-window managers such as MT Manager, but written from scratch.

> **Status:** early version. The code has not been compiled or tested on a device yet.

## Features

- Two independent panes; copy and move between them
- Rename, delete, create folders
- ZIP compression; ZIP, JAR and APK extraction
- APK installation
- Text editor for UTF-8 files up to 256 KB
- Viewers for images and GIF, video, fonts (TTF, OTF) and HEX (read-only, first 4 KB)
- Music player: MP3, WAV, OGG, M4A, FLAC, AAC, Opus
- Basic terminal (non-interactive, 30-second timeout)
- Optional root mode (`su`)
- Setting to show or hide dot files

Playback of some formats depends on the device's codecs.

- File search, ZIP contents view, APK signing, SVG viewer
- Syntax highlighting, font size and app icon settings

## Requirements

- Android 11 (API 30) or newer
- "All files access" permission
- Root access, only for root mode

## Build

**GitHub Actions:** push the project (including `.github`), open **Actions → APK → Run workflow**, then download the `TwinFiles-apk` artifact.

**Locally:** JDK 17, Android SDK 35 and Gradle 8.9:

```sh
gradle assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Usage

- Tap a folder to open it, `..` to go up
- Tap a file to view or edit it
- Long-press an item for file actions; copy and move target the other pane
- Use the toolbar menu for new folders, terminal, root mode and settings

## Root mode warning

Changing or deleting system files can leave a device unable to boot. There is no recycle bin. Back up your data first.

In root mode, ZIP compression is unavailable, and archives and APKs must be copied to phone storage before opening.

## Not included

DEX/smali and resource editing, APK signing, FTP and network storage.
