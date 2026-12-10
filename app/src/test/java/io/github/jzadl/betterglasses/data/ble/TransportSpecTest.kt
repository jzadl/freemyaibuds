package io.github.jzadl.betterglasses.data.ble

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportSpecTest {
    @Test
    fun `advertised ray-ban meta name is a glasses hint`() {
        // Confirmed on physical AiBuds hardware: it advertises this name.
        assertTrue(TransportSpec.isLikelyGlassesName("Ray-Ban Meta"))
        assertTrue(TransportSpec.isLikelyGlassesName("rayban wayfarer"))
    }

    @Test
    fun `stock brandings remain hints`() {
        assertTrue(TransportSpec.isLikelyGlassesName("AiBuds"))
        assertTrue(TransportSpec.isLikelyGlassesName("AI Glass"))
        assertTrue(TransportSpec.isLikelyGlassesName("ABMate Glasses"))
    }

    @Test
    fun `unrelated devices are not hints`() {
        assertFalse(TransportSpec.isLikelyGlassesName("WH-1000XM5"))
        assertFalse(TransportSpec.isLikelyGlassesName(""))
        assertFalse(TransportSpec.isLikelyGlassesName(null))
    }
}
