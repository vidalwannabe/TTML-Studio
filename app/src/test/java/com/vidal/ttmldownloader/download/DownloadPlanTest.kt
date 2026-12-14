package com.vidal.ttmldownloader.download

import com.vidal.ttmldownloader.download.processing.prepareLyrics
import com.vidal.ttmldownloader.download.sources.*
import com.vidal.ttmldownloader.lyrics.*
import com.vidal.ttmldownloader.preferences.DownloadPreferences
import com.vidal.ttmldownloader.storage.uniqueFolder
import org.junit.Assert.*
import org.junit.Test

class DownloadPlanTest {
    @Test fun clipboardOnlyForOneSong() {
        assertFalse(canCopy(false, 1))
        assertTrue(canCopy(true, 1))
        assertFalse(canCopy(true, 0))
        assertFalse(canCopy(true, 2))
        assertFalse(shouldSkip(Destination.Clipboard, false, true))
    }

    @Test fun onlyReplaceControlsSkipping() {
        for (replace in listOf(true, false)) for (exists in listOf(true, false))
            assertEquals(exists && !replace, shouldSkip(Destination.Album, replace, exists))
    }

    @Test fun duplicateAlbums() {
        assertEquals("Orbit (3)", uniqueFolder("Orbit") { it in setOf("Orbit", "Orbit (2)") })
    }

    private val source = Sources(listOf(SourceLyrics("LRCLIB", "[00:01.00]Copper lanterns drift\n")), false)

    @Test fun preferencesSurviveAllModes() {
        for (smart in listOf(true, false)) for (replace in listOf(true, false)) {
            val settings = DownloadPreferences(smart = smart, replace = replace, sync = "plain", type = "ttml")
            val output = prepareLyrics(settings, source, null, emptyList())
            assertEquals(".ttml", output.extension)
            assertTrue(output.text.contains("Copper lanterns drift"))
            assertEquals(Sync.NONE, TtmlInfo.of(output.text).sync)
        }
    }

    @Test fun smartMergeUsesSecondOnlineSource() {
        val raw = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="1s" end="3s">Copper lanterns drift</p></div></body></tt>"""
        val donor = raw.replace("</p>", """<span ttm:role="x-translation" xml:lang="fr">Lueurs de cuivre</span></p>""")
        val sources = Sources(listOf(SourceLyrics("lrc.red", raw, TtmlInfo.of(raw)),
            SourceLyrics("Apple Music (Zarz)", donor, TtmlInfo.of(donor))), false)
        for (smart in listOf(true, false)) {
            val result = prepareLyrics(DownloadPreferences(smart = smart), sources, null, emptyList())
            assertEquals(smart, result.text.contains("Lueurs de cuivre"))
        }
    }

    @Test fun wordTimingStillChecksAllEnabledSourcesOnce() {
        val raw = """<tt><body><div><p begin="1s" end="3s"><span begin="1s" end="2s">Amber</span></p></div></body></tt>"""
        val timed = SourceLyrics("red", raw, TtmlInfo.of(raw))
        assertEquals(Sync.WORD, timed.info!!.sync)
        fun calls(p: DownloadPreferences) = buildList<String> {
            Decision.collect(p, "Example", { add("red"); timed }, { add("apple"); null }, { add("lib"); null })
        }
        val defaults = DownloadPreferences()
        assertEquals(listOf("red", "apple", "lib"), calls(defaults))
        assertEquals(listOf("red"), calls(defaults.copy(smart = false)))
        assertEquals(listOf("apple"), calls(defaults.copy(lrcred = false, lrclib = false)))
    }

    @Test fun disabledSourcesAreNeverUsedAndFailureCanFallBack() {
        val only = DownloadPreferences(lrcred = false, zarz = true, lrclib = true)
        val result = Decision.collect(only, "Example", { error("disabled") }, { null },
            { com.vidal.ttmldownloader.net.Lrclib.Outcome.Instrumental })
        assertTrue(result.instrumental)
        assertTrue(result.lyrics.isEmpty())
    }

    @Test fun synchronizedOutputIsDeterministic() {
        val settings = DownloadPreferences(type = "lrc", sync = "line")
        val a = prepareLyrics(settings, source, null, emptyList())
        val b = prepareLyrics(settings.copy(replace = true, copyContent = true, saveElsewhere = true),
            source, null, emptyList())
        assertEquals(a, b)
        assertEquals(".lrc", b.extension)
        assertEquals(Sync.LINE, LrcInfo.of(b.text).sync)
    }
}
