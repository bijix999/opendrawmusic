package com.opendrawmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawPreviewAudioTest {
    @Test
    fun channelPoolRotatesAndInvalidatesStaleNoteOffTokensOnReuse() {
        val pool = DrawPreviewChannelPool(firstChannel = 16, channelCount = 2)

        val first = pool.acquire(60)
        val second = pool.acquire(62)
        val third = pool.acquire(64)

        assertEquals(16, first.channel)
        assertEquals(17, second.channel)
        assertEquals(16, third.channel)
        assertEquals(60, third.replacedMidi)
        assertFalse(pool.complete(first))
        assertTrue(pool.complete(second))
        assertTrue(pool.complete(third))
        assertEquals(0, pool.activeCount)

        val fourth = pool.acquire(67)
        assertEquals(listOf(fourth), pool.cancelActive())
        assertFalse(pool.complete(fourth))
        assertEquals(0, pool.activeCount)
    }
}
