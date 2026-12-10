package io.github.jzadl.betterglasses.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EndpointNormalizerTest {
    @Test
    fun `adds rtsp scheme to a bare endpoint`() {
        assertEquals("rtsp://192.168.49.1:8554/live", EndpointNormalizer.rtspUrl("192.168.49.1:8554/live"))
    }

    @Test
    fun `keeps an existing rtsp scheme`() {
        assertEquals("rtsp://10.0.0.2/live", EndpointNormalizer.rtspUrl("rtsp://10.0.0.2/live"))
    }

    @Test
    fun `expands a protocol-relative endpoint`() {
        assertEquals("rtsp://host:8554/live", EndpointNormalizer.rtspUrl("//host:8554/live"))
    }

    @Test
    fun `trims nulls quotes and whitespace`() {
        assertEquals("rtsp://host/live", EndpointNormalizer.rtspUrl("\"rtsp://host/live\"\u0000"))
    }

    @Test
    fun `rejects other schemes and blank hosts`() {
        assertNull(EndpointNormalizer.rtspUrl("http://host/live"))
        assertNull(EndpointNormalizer.rtspUrl("rtsp:///live"))
        assertNull(EndpointNormalizer.rtspUrl("   "))
    }

    @Test
    fun `http base defaults to port 8080`() {
        assertEquals("http://192.168.49.1:8080/files", EndpointNormalizer.httpBase("192.168.49.1/files"))
    }

    @Test
    fun `http base keeps an explicit port and path`() {
        assertEquals("http://10.0.0.5:9000/media", EndpointNormalizer.httpBase("http://10.0.0.5:9000/media/"))
    }

    @Test
    fun `http base rejects non-http schemes`() {
        assertNull(EndpointNormalizer.httpBase("ftp://10.0.0.5/files"))
        assertNull(EndpointNormalizer.httpBase(""))
    }

    @Test
    fun `catalogue url appends media config once`() {
        assertEquals("http://host:8080/media.config", EndpointNormalizer.catalogueUrl("http://host:8080"))
        assertEquals("http://host:8080/media.config", EndpointNormalizer.catalogueUrl("http://host:8080/"))
    }
}
