package com.vidal.ttmldownloader.ui.preview

import com.vidal.ttmldownloader.lyrics.LyricsTimeline
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit.VoiceTag.*
import org.junit.Assert.*
import org.junit.Test

class EditorDraftTest {
    private val order = EditorSelection(LyricsTimeline.fromLrc("[00:01.00]A\n[bg: B]").map(LineModel::of))
    private val empty = EditSnapshot(0L, emptyMap(), emptyMap())
    private val change = EditSnapshot(-100L, mapOf(0 to V2), mapOf(0 to GP))

    @Test fun restoresVoiceSelectionTimingAndUndoInOrder() {
        val draft = EditorDraft(change, listOf(empty, change.copy(offsetMs = 0L)), setOf(LineTarget(0, true)))
        val data = draft.encode()!!
        val restored = EditorDraft.decode(data, order)!!
        assertEquals(draft.current, restored.current)
        assertEquals(draft.history, restored.history)
        assertEquals(draft.selected, restored.selected)
        assertNull(EditorDraft.decode(data, EditorSelection(emptyList())))
        assertNull(EditorDraft.decode(data.dropLast(1).toIntArray(), order))
    }

    @Test fun historyBoundRetainsTheMostRecentChanges() {
        var history = emptyList<EditSnapshot>()
        repeat(1000) { history = history.pushEdit(empty.copy(offsetMs = it.toLong())) }
        assertEquals(64, history.size)
        assertEquals(999L, history.last().offsetMs)
        val large = change.copy(voiceEdits = (0..19999).associateWith { V1 })
        assertEquals(listOf(large), listOf(large).pushEdit(large))
    }
}
