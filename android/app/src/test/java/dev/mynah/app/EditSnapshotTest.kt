package dev.mynah.app

import org.junit.Assert.*
import org.junit.Test

class EditSnapshotTest {
    @Test fun insertsAtCursorWithoutDiscardingSurroundingText() {
        assertEquals(EditSnapshot("hello there world", 12, 12), EditSnapshot("hello world", 6, 6).insert("there "))
    }

    @Test fun replacesOnlyTheSelection() {
        assertEquals(EditSnapshot("one new three", 7, 7), EditSnapshot("one old three", 4, 7).insert("new"))
    }

    @Test fun insertsIntoAnEmptyField() {
        assertEquals(EditSnapshot("hello", 5, 5), EditSnapshot("", 0, 0).insert("hello"))
    }

    @Test fun refusesUnknownOrInvalidSelections() {
        assertNull(EditSnapshot("existing", -1, -1).insert("new"))
        assertNull(EditSnapshot("existing", 5, 2).insert("new"))
        assertNull(EditSnapshot("existing", 0, 100).insert("new"))
    }

    @Test fun doesNotEraseSelectionForAnEmptyTranscript() {
        assertNull(EditSnapshot("existing", 0, 8).insert("  "))
    }

    @Test fun preservesUnicodeAndUsesAndroidUtf16Offsets() {
        assertEquals(EditSnapshot("🎤 café", 7, 7), EditSnapshot("🎤 ", 3, 3).insert("café"))
    }
}
