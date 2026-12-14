package com.vidal.ttmldownloader.preferences

import android.content.SharedPreferences
import com.vidal.ttmldownloader.lyrics.ExtraFormat
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class DownloadDefaultsTest {
    private fun read(vararg entries: Pair<String, Any>): DownloadPreferences {
        val data = mapOf(*entries)
        val type = SharedPreferences::class.java
        val prefs = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "getBoolean", "getString" -> data[args[0]] ?: args[1]
                else -> error(method.name)
            }
        } as SharedPreferences
        return prefs.downloadPreferences()
    }

    @Test fun firstInstall() {
        val p = read()
        assertFalse(p.replace)
        assertEquals(ExtraFormat.INLINE, p.extras.translation.format)
        assertEquals(ExtraFormat.ORIGINAL, p.extras.romanization.format)
    }

    @Test fun upgradeResetsOnlyReplaceAndTranslationFormat() {
        for (backup in listOf(true, false)) {
            val p = read("force" to true, "backup" to backup, "translationFormat" to "APPLE",
                "romanizationFormat" to "APPLE", "translationLanguage" to "fr", "smartMerge" to false)
            assertFalse(p.replace)
            assertEquals(ExtraFormat.INLINE, p.extras.translation.format)
            assertEquals(ExtraFormat.APPLE, p.extras.romanization.format)
            assertEquals("fr", p.extras.translation.language)
            assertFalse(p.smart)
        }
    }

    @Test fun explicitChoicesSurviveLegacyValues() {
        val p = read("force" to false, "replaceExistingLyrics" to true,
            "translationFormat" to "INLINE", "translationTagFormat" to "ORIGINAL")
        assertTrue(p.replace)
        assertEquals(ExtraFormat.ORIGINAL, p.extras.translation.format)
    }
}
