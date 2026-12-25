# Less Manager

Less Manager is a lightweight Android dual-pane file manager written in Java and styled with Material 3. It combines everyday file operations, archive tools, file viewers, and optional root access in a compact interface.

## Features

### File management

- Dual-pane navigation with independent directory history
- Copy, move, rename, and permanently delete files
- Create folders and files
- Navigate back and forward between directories
- Pin frequently used folders
- Search files outside root mode
- Sort by name, date, or size
- Show or hide hidden files and file dates
- Switch between system, light, and dark themes
- Adjust the application font size

### Archive support

- View the contents of ZIP, JAR, APK, APKS, and RAR archives
- Extract supported archives
- Compress files and folders into ZIP files
- Browse archive contents directly

> ZIP operations are unavailable while root mode is enabled.

### Viewers and editors

- Images: PNG, JPEG, WebP, GIF, BMP, and HEIC
- Animated GIF playback
- Video: MP4, MKV, WebM, 3GP, and MOV
- Fonts: TTF and OTF
- UTF-8 text editor with syntax highlighting and undo/redo
- Read-only hexadecimal viewer for large or unsupported files
- HTML, SVG, and XML viewers
- Binary XML decompilation and resource string extraction
- DEX and ARSC tools

Text files up to 256 KB can be opened in the built-in editor. Larger or unsupported files open in hexadecimal view.

### Audio player

- MP3, WAV, OGG, M4A, FLAC, AAC, and Opus playback
- Material 3 full-screen player
- Embedded cover art and track metadata
- Playback seek control
- Previous and next track navigation
- Shuffle and repeat modes
- Synchronized LRC lyrics
- Plain-text lyrics
- Embedded unsynchronized ID3 lyrics

To use local lyrics, place an `.lrc` or `.txt` file beside the audio track and use the same filename.

> Audio and video format support can vary by Android device codec.

### Advanced tools

- Non-interactive shell terminal with a 30-second command timeout
- Optional root-mode file operations using `su`
- APK installation and archive inspection
- APK extraction and signing tools
- Shell script editing and execution
- P12/PFX signing-key import

## Requirements

- Android 11 or newer (API 30+)
- JDK 17
- Android SDK 35
- All files access permission
- Root access only if root mode is used

## Build

### With GitHub Actions

1. Push the project to GitHub.
2. Open **Actions** in the repository.
3. Run the **APK** workflow.
4. Download the `TwinFiles-apk` artifact.

The workflow builds a debug APK using JDK 17 and Gradle 8.9.

### Local build

Install JDK 17 and Android SDK 35, then run:

```sh
gradle assembleDebug
```

If Gradle is not installed globally, use the project wrapper if one is added to the repository.

The debug APK is created at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Using the app

- Tap a folder to open it.
- Use `..` or the Back button to move up.
- Tap a file to open the appropriate viewer or editor.
- Long-press a file or folder to copy, move, rename, delete, or compress it.
- Use the bottom bar to navigate between panes or open the active directory in the opposite pane.
- Open the menu for search, settings, terminal, and root mode.
- Use the Places menu to access internal storage, Downloads, DCIM, Music, Documents, or pinned items.

## Permissions

On first launch, the app requests access to manage all files. This permission is required for browsing and modifying files outside the app's private storage.

The app also declares package-install and network permissions for APK installation and supported app features.

## Root mode warning

Root mode can modify protected system files. Deleting or changing the wrong system item can make a device unstable or prevent it from booting.

- Always create a backup before root operations.
- The app does not provide a recycle bin.
- There is no undo for permanent deletion.
- ZIP compression and direct archive/APK operations in system locations may require copying files to normal phone storage first.

## Known limitations

- RAR support is read-oriented and may differ between Android devices.
- Playback and codec support depend on the device.
- Search and archive browsing are unavailable or limited in root mode.
- The app does not provide cloud storage, FTP, SFTP, or network shares.
- Destructive operations are performed directly.

## Contributing

Contributions are welcome. Before submitting a change:

1. Build the project with `gradle assembleDebug`.
2. Test file operations on a non-system directory.
3. Test both light and dark themes.
4. Verify any viewer or player changes on an Android device.
