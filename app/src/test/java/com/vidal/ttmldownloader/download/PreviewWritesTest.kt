package com.vidal.ttmldownloader.download

import com.vidal.ttmldownloader.download.output.PreviewWrites
import org.junit.Assert.*
import org.junit.Test

class PreviewWritesTest {
    @Test fun noWriteDoesNotReloadEvenAfterAnotherRound() {
        val previous = PreviewWrites()
        previous.corrected("a", "a", "song.lrc")
        assertNull(PreviewWrites().forPreview("a"))
    }

    @Test fun correctionReloadsOnlyTheOpenDocumentEvenWithStableId() {
        val writes = PreviewWrites()
        writes.corrected("lrc", "lrc", "song.en.elrc")
        assertNull(writes.forPreview("ttml"))
        assertEquals(PreviewWrites.File("lrc", "song.en.elrc"), writes.forPreview("lrc"))
        writes.corrected("ttml", "new", "song.xml")
        assertEquals(PreviewWrites.File("new", "song.xml"), writes.forPreview("ttml"))
        assertEquals("lrc", writes.forPreview("lrc")?.id)
    }

    @Test fun replacementSelectsTheWrittenFormatIncludingFirstDownload() {
        val writes = PreviewWrites()
        writes.replaced("new", "song.lrc")
        for (id in listOf("", "old.ttml", "old.lrc")) {
            assertEquals(PreviewWrites.File("new", "song.lrc"), writes.forPreview(id))
        }
    }
}
