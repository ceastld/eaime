package cc.alinko.eaime

import org.junit.Assert.*
import org.junit.Test

/** Drive the same Rust snapshot used by Keyboard and the Windows TSF probe. */
class CompositionTest {
    @Test fun editAndSelectThroughJni() {
        val corrected = Native.compose("nihaox").backspace!!
        val whole = Native.compose(corrected, "你")
        assertEquals("你好", whole.finalized)
        val first = whole.choices.single { it.text == "你" }
        assertFalse(first.pinned)
        assertEquals("hao", first.remaining)
        assertEquals("好", Native.compose(first.remaining).finalized)
        assertEquals("你好", Native.compose("64426").finalized)
        assertEquals("", Native.compose("6").backspace)
        assertNull(Native.compose("").backspace)
        assertTrue(Native.compose("q".repeat(30)).full)
    }

    @Test fun onlyAnExplicitWholeWordCanBePinned() {
        val pinned = Native.compose("ni", "呢")
        assertTrue(pinned.choices.first().pinned)
        assertEquals("呢", pinned.finalized)
        assertEquals("你", Native.compose("ni").finalized)
        assertEquals("你", Native.compose("ni", "unknown").finalized)
    }
}
