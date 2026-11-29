# TTML Downloader

> **100% made with Claude Opus 5.5.** Every line of code, the design and the icons in this app were written by [Claude](https://claude.com/claude-code) (Opus 5.5, by Anthropic).

An Android app that downloads synced lyrics for the music on your phone.

## Your music

- Finds `.flac`, `.mp3`, `.m4a`, `.opus` and `.ogg` files in the folders you choose (in Settings) and reads each song's ISRC from its tags. You can browse into folders and pick several at once.
- Opens instantly with the list it saved last time. The Rescan button reads every folder again.
- Shows the songs grouped by album, with covers, a search box, sorting (album, artist, date modified, most missing lyrics, most songs) and filters (with or missing lyrics, TTML, LRC, both, line-synced, censored, errors, and one per folder).
- Tags each lyrics file as word synced, line synced or plain lyrics, and marks the lyrics this app saved.
- Long-press to select songs or whole albums, then download or delete only those.

## Downloading

- Downloads TTML lyrics (word-synced, with voices and background vocals) from [lrc.red](https://lrc.red). Songs without an ISRC, or with an ISRC lrc.red doesn't know, are looked up by title and artist, with the duration checked.
- Uses [LRCLIB](https://lrclib.net) too: it saves an `.lrc` when lrc.red has no lyrics, replaces censored words (`****`), and prefers word-synced lyrics when their timing matches.
- Doesn't favor a source: the best sync wins (word synced > line synced > plain lyrics). On a tie, lrc.red is used.
- Skips songs that already have lyrics, unless **Download and replace** is on.
- Saves every TTML in the standard TTML format, or in the Apple Music format for players that don't support standard TTML, like Symfonium.
- Writes each file as `.part` first, keeps downloading in the background, and retries a song when the network drops. A floating card shows the progress and, at the end, a summary of the round.

## Fixing the lyrics you have

- **Preview:** tap a song to play it with its lyrics highlighted line by line (and word by word). Shift the timing from −5 s to +5 s and save it to the file without converting it, or delete the lyrics.
- **Fix censored words:** with the Censored filter on, replaces the `****` in TTML lyrics with the words from LRCLIB, without changing the timing.
- **Convert TTML format:** with the TTML filter on, converts the TTML files you have to the Apple Music format or to standard TTML, without downloading them again.

## Settings

- Turn lrc.red and LRCLIB on or off. lrc.red asks apps for an email and a website; without them, the app downloads from LRCLIB only.
- Changes only apply when you tap the save button, and leaving with unsaved changes asks first.
