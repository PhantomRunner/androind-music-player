# Changelog

## 1.4.0

**Which file to download:** `local-music-standard` is the player for everyone. `crimson-music-observer` is the author's own edition.

### Added
- Downloads by link: paste a link to an audio file, or share it from the browser. The app shows the name and size and asks before it downloads anything.
- ZIP albums are unpacked into a folder of their own.
- Downloads go on while the app is closed and continue after the connection breaks. They can wait for Wi-Fi.
- Files that are already on the phone are not downloaded again.

## 1.3.1

**Which file to download:** `local-music-standard` is the player for everyone. `crimson-music-observer` is the author's own edition.

### Added
- Local Music, a neutral edition for everyone. It is a separate app and can be installed next to the Observer edition.

### Fixed
- Checking for updates failed when too many requests reached GitHub from one address, for example on a mobile network.
- When GitHub does not answer, the app no longer tells you to check your connection.

## 1.3.0

### Added
- Four new themes: Ocean, Forest, Rose and Black.
- Two editions of the app. The Observer edition updates only to the Observer edition.
- Observer edition: fonts and signature in the 1AM style.

## 1.2.0

### Changed
- Settings are grouped into six sections and fit on one screen. Each shows its current value and opens in place.
- Shorter descriptions of settings.

## 1.1.0

### Added
- Swipe down on the artwork to close the player and return to the previous screen.

### Fixed
- Pressing Back twice in the player could also close the screen under it.

## 1.0.0

### Added
- Equalizer with presets, speed, pitch and silence skipping.
- Daily mixes: favourites, one artist, not heard yet and forgotten tracks.
- Lyrics from the tags of audio files, and support for lyrics in the Windows-1251 encoding.
- Widget, app shortcuts and voice requests to play music.
- Library and search for Android Auto.
- Favourite and Shuffle buttons in the notification.
- Automatic updates from GitHub releases.
- Sharing a listening summary as text.

### Fixed
- Pressing a headset button while the app was closed and the queue was empty could crash the app.
- Linked lyrics were missing from backups and were lost when a track was linked again.

### Changed
- The build checks that a new version can be installed over the previous one.
- Release builds are shrunk and optimized with R8.
- Backups now use format 3. Older backups can still be read, but app version 0.4.0 cannot read new ones.
