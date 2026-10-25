package com.github.mytv.android.ui.material

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupRegistryTest {
    @Test
    fun sameKeyReplacesContentWithoutAddingAnotherPopup() {
        val registry = PopupRegistry()
        val first = PopupState(key = "detail")
        val updated = PopupState(key = "detail")
        registry.register(first)
        registry.register(first)
        registry.register(updated)
        assertEquals(1, registry.popups.size)
        assertSame(updated, registry.popups.single())
        // An older registration's disposal cannot remove its replacement.
        registry.unregister(first)
        assertSame(updated, registry.popups.single())
        registry.unregister(updated)
        assertTrue(registry.popups.isEmpty())
    }

    @Test
    fun repeatedOpenCloseDoesNotRetainEntriesOrAffectAnotherHost() {
        val registry = PopupRegistry()
        val otherHost = PopupRegistry()
        val other = PopupState(key = "detail")
        otherHost.register(other)
        repeat(100) {
            val popup = PopupState(key = "detail")
            registry.register(popup)
            registry.unregister(popup)
            assertTrue(registry.popups.isEmpty())
        }
        assertSame(other, otherHost.popups.single())
    }
}
