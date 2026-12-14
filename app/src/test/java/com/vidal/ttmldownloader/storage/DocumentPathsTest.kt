package com.vidal.ttmldownloader.storage

import org.junit.Assert.*
import org.junit.Test

class DocumentPathsTest {
    @Test fun rootAndBoundaries() {
        assertTrue(inside("primary:Music", "primary:"))
        assertTrue(inside("primary:Music/A", "primary:Music"))
        assertFalse(inside("primary:Music", "primary:Music"))
        assertFalse(inside("primary:Music2", "primary:Music"))
    }
}
