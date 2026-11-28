# TTML Downloader

> **100% made with Claude Opus 5.5.** Every line of code, the design and the icons in this app were written by [Claude](https://claude.com/claude-code) (Opus 5.5, by Anthropic).

An Android app that downloads synced lyrics for the music on your phone.

- Finds `.flac` and `.mp3` files in the folders you choose and reads each song's ISRC. You can browse into folders and pick several at once, and the app remembers what it read, so it only rescans folders that changed.
- Downloads TTML lyrics (word-synced, with voices and background vocals) from [lrc.red](https://lrc.red). Songs without an ISRC, or with an ISRC lrc.red doesn't know, are looked up by title and artist, with the duration checked.
- Saves every TTML in the standard TTML format, or in the Apple Music format for players that don't support standard TTML, like Symfonium.
- Uses [LRCLIB](https://lrclib.net) as a fallback: it saves an `.lrc` when lrc.red has no lyrics, replaces censored words (`****`), and prefers word-synced lyrics when their timing matches.
- Keeps the better lyrics: a word-synced `.lrc` you already have stays unless the TTML adds more voices, and lyrics with timing beat lyrics without it.
- Keeps existing lyrics unless **Download and replace** is on, and can delete every lyrics file in the chosen folders before a fresh download.
- Writes each file as `.part` first, keeps downloading in the background, and retries a song when the network drops.
- Works without a contact too: lrc.red asks apps for an email and a website, and without them the app downloads from LRCLIB only.
