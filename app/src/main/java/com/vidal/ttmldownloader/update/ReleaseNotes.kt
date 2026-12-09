package com.vidal.ttmldownloader.update

/**
 * Notas de cada versão, guardadas no app (aparecem sem internet). A tela inicial mostra as da
 * versão nova na primeira abertura depois de atualizar.
 */
object ReleaseNotes {
    private val NOTES = mapOf(
        "5.0.15" to listOf(
            "Round report: fixed words show one line per restored word, with the censored forms it replaced below.",
        ),
        "5.0.14" to listOf(
            "LRCLIB: word-synced lyrics saved under a different title (such as \"Title (feat. Artist)\") are now found.",
            "TTML files: censored words are now fixed with any word that fits, not only common profanity.",
            "Fully censored words (\"****\") are fixed with any word that fits only when the same source already fixed another word in the song; otherwise only common profanity is used.",
            "Clean-version words such as \"darn\" and common words such as \"that\" are no longer used to fix censored words.",
        ),
        "5.0.10" to listOf(
            "Fixing censored words now finds more of them, in TTML and LRC files, thanks to better word matching.",
        ),
        "5.0.9" to listOf(
            "LRC files: censored words are now fixed with any word that fits, not only common profanity.",
            "LRC files: clean versions of the lyrics are no longer used to fix censored words.",
            "LRC files: words missing next to a censored word are restored along with it.",
            "LRC files: a fixed word that had a timestamp on each letter now gets a single timestamp.",
        ),
        "5.0.5" to listOf(
            "Censored words in LRC files with a timestamp on each letter are now found and fixed, keeping the timing of each letter.",
            "Downloading songs that already have lyrics now offers to open Settings to turn on Download and replace.",
        ),
        "5.0.3" to listOf(
            "Downloads now fix censored words in the lyrics a song keeps, including LRC files.",
            "Fix censored words now also works on LRC files.",
            "New Uncensored badge on lyrics whose censored words were fixed.",
        ),
        "5.0" to listOf(
            "App renamed from TTML Downloader to TTML Studio.",
            "Swipe to dismiss the Now playing card.",
            "Quick actions on the Now playing card to jump to the artist, album/folder, or open the active music player.",
            "New Voice editor for TTML and LRC files: assign singers (v1–v5, group, background, or none), select multiple lines (tap, long press, or drag), undo step by step, and discard changes.",
            "Choose which file to open when a song has multiple lyrics files (TTML, LRC, or embedded).",
            "Edited badge shown on songs whose voices or timing were edited.",
            "New Apple Music (zarz) lyrics source.",
            "New Clean download button to replace lyrics with the raw source file.",
            "Downloads now follow the current song list sort order.",
            "Improved LRCLIB and lrc.red matching.",
            "Download report now lists every fixed censored word and the source used.",
            "Added fast scrollbar and scroll-to-top button.",
            "Added \"Embedded\" pill that shows its sync status. This is just for information, TTML Studio won't touch file tags.",
            "Kinda faster search and app startup on large libraries.",
            "Improved LRC ↔ TTML conversion.",
            "Broader support for multi-timestamp LRC, hh:mm:ss:ff timestamps, and TTML namespaces.",
            "Reads hyphenated ISRCs and unsynchronized ID3v2 tags when matching songs.",
            "Settings reorganized into categories: Appearance and behavior, Library, Downloads, and About.",
            "New Auto scroll option to scroll expanded artists or albums to the top of the list.",
        ),
        // Release com as notas de todas as versões sem release desde a 3.29 (até a 3.124), resumidas
        "4.0" to listOf(
            "New Now playing card (Settings › Tweaks) shows the song playing in other apps, from your library only.",
            "Tap the Now playing card to see the lyrics in sync with that player, and adjust the timing live.",
            "Download missing lyrics straight from the Now playing card.",
            "The lyrics screen shows who sings, background vocals, translations and romanizations.",
            "New download button on the lyrics screen to get the lyrics for that song again.",
            "Lyrics follow when you drag the song position.",
            "The lyrics screen shows lyrics embedded in the music file.",
            "New Sync preference and Lyrics type options, with automatic conversion that keeps singers and background vocals.",
            "Download and replace keeps your lyrics when the new ones are worse, and carries over singers, translations and uncensored words from them.",
            "Stop now stops right away.",
            "Select songs to download their lyrics.",
            "Combine filter chips, plus a new Instrumental filter.",
            "Rescan and Settings stay at hand while you scroll.",
            "The list appears in one step after a scan, and stays at the top when you come back to the app.",
            "With Group using tags, search shows matching artists first, then albums, then songs.",
            "Search groups can be closed, and tapping outside the search closes the keyboard.",
            "Reads many more LRC and TTML features, other text encodings, and lyrics saved as .xml, .elrc, .yrc, .vtt, .srt or .txt.",
            "New Appearance section in Settings: Light, Dark or Follow system, Dynamic colors and Pure black.",
            "Opening the app from its icon goes back to the screen that was already open.",
            "Swipes that start on the navigation bar no longer tap the app.",
        ),
        "3.124" to listOf(
            "Opening the app from its icon goes back to the screen that was already open, instead of opening another copy on top.",
        ),
        "3.123" to listOf(
            "The list stays at the top when you come back to the app.",
        ),
        "3.122" to listOf(
            "The Now playing card and the lyrics screen that follows the player no longer close while the song plays in players that show the lyrics in the song title, like Symfonium.",
            "While selecting, the arrow opens and closes artists and albums; tapping the rest of the row selects them.",
            "With Group using tags, search shows matching artists first, then albums, then songs.",
            "Swipes that start on the navigation bar no longer tap the app.",
        ),
        "3.115" to listOf(
            "The Now playing card no longer shows up for songs that aren't in your library.",
            "After a scan, the song list shows up once, with names and covers already loaded, instead of changing right after appearing.",
        ),
        "3.111" to listOf(
            "New Appearance section in Settings: choose Light, Dark or Follow system, and Pure black moved there.",
            "While searching, artists and albums can be closed again; changing the search opens them all.",
            "Tapping anywhere outside the search box closes the keyboard.",
            "New Instrumental filter, and the Now playing card shows when a song is instrumental.",
            "With Download and replace, the app keeps the lyrics you already have when the new ones have less sync or fewer singers, and songs that kept their lyrics no longer show up as instrumental or missing in the summary.",
            "Download and replace no longer deletes .txt, .srt or .vtt files that share the song's name.",
            "Stop now stops right away, even while the app waits for lrc.red or LRCLIB.",
            "Errors reading or saving a file no longer show up as network errors.",
            "Fixed an error when downloading lyrics again after deleting them on the lyrics screen.",
            "The lyrics screen following another player no longer brings the app to the front when the song changes.",
        ),
        "3.92" to listOf(
            "Lyrics downloaded on the lyrics screen replace the old ones on the same screen, without reopening it.",
            "The download card on the home screen only shows up when songs are selected. To download lyrics, select the songs first.",
            "The download summary shows one pill per lyrics format and sync, like \"TTML · Word synced 3\".",
        ),
        "3.88" to listOf(
            "While you drag the song position on the lyrics screen, the lyrics scroll along with it.",
            "With a filter on, each artist and album in the list shows how many of its lyrics (or songs) match the filter.",
            "Fixed the download progress on the lyrics screen pushing the delete button off the screen.",
        ),
        "3.80" to listOf(
            "Now playing only follows songs playing from files on your device. Streaming apps and streamed tracks (Spotify, YouTube, Apple Music and others) are ignored.",
        ),
        "3.73" to listOf(
            "The lyrics screen has a download button next to delete: it downloads the lyrics for that song again and replaces the current ones, even with Download and replace off. The button shows the download progress, and the new lyrics appear right away on the same screen. If nothing is found, the current lyrics stay.",
            "The lyrics screen shows \"by app\" next to the lyrics format when the app downloaded those lyrics.",
            "New option Sync preference, in Settings › Downloads: word synced (as before), line synced or plain lyrics. Lyrics with more sync are converted down; line synced falls back to plain lyrics.",
            "New option Lyrics type, in Settings › Downloads: both (as before, TTML first), TTML or LRC. Lyrics in the other format are converted; converting to LRC leaves out background vocals and singers, and the song's status says so.",
            "Converted lyrics say \"Converted to TTML\" or \"Converted to LRC\" in their lyrics pill.",
        ),
        "3.66" to listOf(
            "The Now playing card shows up as soon as a song starts playing, without waiting for something to change in the app.",
            "The Now playing card shows the format of each lyrics file (TTML, LRC or another) with its sync, like the list does.",
        ),
        "3.60" to listOf(
            "The download report shows how many lyrics came word synced, line synced or plain, and its pills wrap to new lines.",
            "Tapping the background of the player and timing cards on the lyrics screen no longer reaches the lyrics behind them.",
            "Tapping a song without lyrics does nothing.",
        ),
        "3.57" to listOf(
            "The top of the list stays on screen while you scroll: the app name moves away and Rescan and Settings move next to Songs.",
            "The Now playing card shows the lyrics type, keeps its buttons on a row below the song name and has an X to close it until the next track.",
            "The current lyrics line now sits at the top of the lyrics screen, just below the song details.",
            "Opening, closing and filtering the list no longer leaves rows covered or hidden for a moment.",
            "Developer tool: tools/motion-check records each animation on the phone over adb and points out broken ones.",
        ),
        "3.52" to listOf(
            "The Now playing card no longer disappears for a moment when the player changes tracks.",
            "Changing the sort order or a filter applies to the list in one step, even when a chip changes two filters at once.",
        ),
        "3.50" to listOf(
            "Fixed the app closing when opening lyrics.",
            "Fixed Show and Hide in the Music folders card: the folders open and close without the rest of the card flashing.",
            "The arrow that opens a group works the same as tapping the group, also while selecting; during a search, when every group is open, it's dimmed.",
            "Saving the timing of a TTML file with times in frames or ticks now works.",
            "Lyrics sync is read again once, since 3.45 could store it wrong.",
        ),
        "3.45" to listOf(
            "New option Now playing, in Settings › Tweaks: shows the song playing in other apps at the top of the list. It needs notification access; the app doesn't read your notifications.",
            "Tap the Now playing card to see the lyrics in sync with the other app's player: play, pause and tapping a line control that player, and the screen follows when the song changes.",
            "On the Now playing lyrics screen, the timing can be adjusted live and saved to the lyrics file.",
            "The Now playing card downloads the lyrics of a song that doesn't have them yet, and says when the song isn't in your library.",
            "Lyrics show who sings: the first singer on the left, the second on the right, the group in the middle, and background vocals below the line in a smaller font.",
            "Translations and romanizations in TTML and LRC files show below each line.",
            "Syllables of the same word are no longer split by spaces on the lyrics screen.",
            "Tapping a line goes straight to it, without jumping back and forth.",
            "Filter chips can be combined: All, With lyrics and Missing stay one at a time; the others add up within their group (format, sync, folder) and narrow down across groups. Tap a chosen chip to clear it.",
            "The select all button left the toolbar: long press a song to select, and use Select all at the top.",
            "LRC: reads [offset:], times with hours, word times in square brackets, background vocal lines [bg:], singer marks (v1:, M:, F:, D:), lines without text as the end of the previous line, and section lines like [Chorus].",
            "TTML: reads dur, times in hours, minutes, frames, ticks and SMPTE, mixed time counting, lines timed only by their words, line breaks, single quotes, comments and CDATA.",
            "Lyrics in UTF-16, Latin-1 or GBK and files with a BOM are read correctly.",
            "Finds lyrics saved as .xml, .elrc, .yrc, .vtt, .srt or .txt, and lyrics with a slightly different name, like Song.en.lrc.",
            "The lyrics screen can show lyrics embedded in the music file.",
        ),
        // Release com as notas de todas as versões sem release desde a 2.53
        "3.29" to listOf(
            "New option Group using tags, in the Music folders card: groups songs by the artist and album tags of each file, read from Android's music index, instead of their folders.",
            "The first time you add a folder, the app asks whether to group songs by tags or by folders.",
            "With Group using tags on, songs show their track number and title from the tags, in track order.",
            "With Group using tags on, downloads and album covers use Android's music index instead of opening each file, and Rescan asks Android to reread the tags of changed songs.",
            "Without Group using tags, songs show their file name as it is.",
            "Settings are saved as soon as you change them.",
            "New option Animate lyrics: on the lyrics screen, the line being sung zooms in and word synced lyrics fill smoothly as they are sung.",
            "The lyrics screen uses the song title from the file's tags; hold the title to see it in full.",
            "New button to select all the songs shown; tap it again to clear the selection.",
            "When you scroll, a bar at the top keeps search, Rescan and Settings at hand.",
            "New Dynamic colors switch in Settings › Tweaks: on, the app follows your wallpaper colors; off, it uses its own colors.",
            "New installs start with every option off except the lyrics sources.",
            "Fixed the app closing by itself a few seconds after opening.",
            "The list shows as soon as the scan ends; lyrics sync and covers load in the background, keeping their progress.",
            "Rescan keeps the lyrics sync already read, so the tags show right away.",
            "Faster song list and filters in big libraries.",
            "Lyrics from LRCLIB that only hold the song details count as instrumental and aren't saved.",
            "Instrumental songs get their own tag, kept after a rescan.",
            "Lyrics open from the pencil button on each song.",
            "Lyrics the app can't read show as Unknown format, with their own filter.",
            "New option: Backup instead of replacing moves the replaced lyrics to an old_lyrics folder.",
            "Auto update checks for a new version when you turn it on and every time you come back to the app.",
        ),
        "3.18" to listOf(
            "New option Group using tags: groups the list by the artist and album tags of your songs instead of their folders.",
            "With Group using tags on, Rescan asks Android to reread the tags of songs changed since they were indexed.",
            "Settings are saved as soon as you change them.",
            "New option Animate lyrics: on the lyrics screen, the line being sung zooms in and word synced lyrics fill as they are sung.",
            "New installs start with every option off except the lyrics sources.",
        ),
        "3.12" to listOf(
            "New button to select all the songs shown; tap it again to clear the selection.",
            "When you scroll, a bar at the top keeps search, Rescan and Settings at hand.",
            "Hold the song title on the lyrics screen to see it in full.",
            "The lyrics screen uses the song title from the file's tags when there is one.",
        ),
        "3.1" to listOf(
            "New Dynamic colors switch in Settings › Tweaks: on, the app follows your wallpaper colors; off, it uses its own colors.",
        ),
        "2.93" to listOf(
            "Faster song list in big libraries: selecting songs and download updates no longer rebuild the whole list.",
        ),
        "2.91" to listOf(
            "Fixed the app closing by itself a few seconds after opening.",
            "The list shows as soon as the scan ends; lyrics sync and covers load in the background.",
            "Rescan keeps the lyrics sync already read, so the tags show right away.",
            "Lyrics from LRCLIB that only hold the song details count as instrumental and aren't saved.",
            "Instrumental songs get their own tag, kept after a rescan.",
            "Lyrics open from the pencil button on each song.",
        ),
        "2.80" to listOf(
            "Rescan also reads the lyrics sync and album covers, so albums open ready the first time.",
        ),
        "2.70" to listOf(
            "Auto update checks for a new version every time you come back to the app.",
        ),
        "2.69" to listOf(
            "Lyrics sync is read in the background and keeps its progress, so filters load once and stay fast.",
            "Smoother song list and lyrics editor.",
        ),
        "2.62" to listOf(
            "Filters load faster.",
        ),
        "2.60" to listOf(
            "Lyrics the app can't read show as Unknown format, with their own filter.",
            "New option: Backup instead of replacing moves the replaced lyrics to an old_lyrics folder.",
            "Auto update also checks for a new version when you turn it on.",
        ),
        "2.53" to listOf(
            "Download and delete only touch the songs shown when a filter or search is on.",
            "Convert TTML format removed.",
            "Faster song list, sync reading and downloads.",
        ),
        "2.50" to listOf(
            "Added word sync and plain lyrics filters.",
        ),
        "2.44" to listOf(
            "Faster song scan: folders are read several at a time.",
            "Pause and resume downloads.",
        ),
        "2.36" to listOf(
            "Contact removed.",
        ),
        "2.28" to listOf(
            "Lyrics tags in sync colors: green for word synced, blue for line synced, orange for plain lyrics.",
            "Tap a number in the download summary to see those songs.",
            "Songs by artist, pure black background and a longer timing range in the new Tweaks section.",
            "Contact for lrc.red in its own popup.",
            "Automatic updates from GitHub (off by default).",
            "The song search keeps going when you leave the screen, and album covers load once.",
        ),
    )

    fun of(version: String): List<String>? = NOTES[version]
}
