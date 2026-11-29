# TTML Downloader

- **Finds the right song:** the app reads the ISRC in your files and uses it to find the exact recording on lrc.red. If a song has no ISRC, it searches by title, artist and duration instead, so you still get lyrics for the version you have and not a live take or a remix.
- **Gets the best lyrics available:** it checks both lrc.red and LRCLIB and keeps whichever is better synced, word by word when possible and line by line when not. If you already have good word-synced lyrics for a song, it leaves them as they are.
- **Fixes the lyrics you already have:** censored words like "f***" are swapped back for the real words without changing the timing. If the lyrics run a little early or late, you can play the song in the lyrics editor and adjust the timing until it matches.

> **100% made with Claude Opus 5.5.** Every line of code, the design and the icons in this app were written by [Claude](https://claude.com/claude-code) (Opus 5.5, by Anthropic).
