# TTML Downloader

> **100% made with Claude Opus 5.5.** Every line of code, the design and the icons in this app were written by [Claude](https://claude.com/claude-code) (Opus 5.5, by Anthropic).

An Android app that downloads synced lyrics for the music on your phone.

- Finds `.flac` and `.mp3` files in the folders you choose and reads each song's ISRC.
- Downloads TTML lyrics (word-synced, with voices and background vocals) from [lrc.red](https://lrc.red).
- Converts every TTML to the standard TTML format, or to the Apple Music format, which works in more players.
- Uses [LRCLIB](https://lrclib.net) as a fallback: it saves an `.lrc` when lrc.red has no lyrics, replaces censored words (`****`), and prefers word-synced lyrics when their timing matches.
- Never overwrites an existing `.lrc`, writes each file as `.part` first, and keeps downloading in the background.

## Build

Requires JDK 17 and the Android SDK (platform 34). `build.sh` builds the debug APK with the tools in `../android-tools`:

```bash
./build.sh
```

Lyrics come from lrc.red and LRCLIB. lrc.red asks every app to send a contact (email and website) with each request; add yours in **Settings**.

Made by [vidalwannabe](https://github.com/vidalwannabe).
