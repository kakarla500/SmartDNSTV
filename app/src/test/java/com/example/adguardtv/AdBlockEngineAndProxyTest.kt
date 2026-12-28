package com.example.adguardtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AdBlockEngineAndProxyTest {

    @Test
    fun testPrimeVideoAdDomainsBlocked() {
        assertTrue(AdBlockEngine.shouldBlock("aax-us-east.amazon-adsystem.com"))
        assertTrue(AdBlockEngine.shouldBlock("aax-eu.amazon-adsystem.com"))
        assertTrue(AdBlockEngine.shouldBlock("mads.amazon-adsystem.com"))
        assertTrue(AdBlockEngine.shouldBlock("fls-eu.amazon.in"))
        assertTrue(AdBlockEngine.shouldBlock("unagi.amazon.in"))
        assertTrue(AdBlockEngine.shouldBlock("device-metrics-us-2.amazon.com"))
        assertTrue(AdBlockEngine.shouldBlock("aan.amazon.in"))
        assertTrue(AdBlockEngine.shouldBlock("advertising.amazon.com"))
        assertTrue(AdBlockEngine.shouldBlock("sub.aax-fe.amazon-adsystem.com."))
        assertTrue(AdBlockEngine.isPrimeVideoAdDomain("aax-us-west.amazon-adsystem.com"))
    }

    @Test
    fun testPrimeVideoCorePlaybackNeverBlocked() {
        assertFalse(AdBlockEngine.shouldBlock("www.primevideo.com"))
        assertFalse(AdBlockEngine.shouldBlock("primevideo.com"))
        assertFalse(AdBlockEngine.shouldBlock("aiv-cdn.net"))
        assertFalse(AdBlockEngine.shouldBlock("s3.eu-west-1.aiv-cdn.net"))
        assertFalse(AdBlockEngine.shouldBlock("atv-ps.amazon.com"))
        assertFalse(AdBlockEngine.shouldBlock("atv-ps-eu.amazon.com"))
        assertFalse(AdBlockEngine.shouldBlock("api.amazonvideo.com"))
        assertFalse(AdBlockEngine.shouldBlock("dmqdd6hw24ucf.cloudfront.net"))
        assertFalse(AdBlockEngine.shouldBlock("m.media-amazon.com"))
    }

    @Test
    fun testOtherOttAdDomainsBlocked() {
        assertTrue(AdBlockEngine.shouldBlock("adservice.google.com"))
        assertTrue(AdBlockEngine.shouldBlock("imasdk.googleapis.com"))
        assertTrue(AdBlockEngine.shouldBlock("pubads.g.doubleclick.net"))
        assertTrue(AdBlockEngine.shouldBlock("ads.hotstar.com"))
        assertTrue(AdBlockEngine.shouldBlock("hesads.akamaized.net"))
        assertTrue(AdBlockEngine.shouldBlock("ads.jiocinema.com"))
        assertTrue(AdBlockEngine.shouldBlock("ads.sonyliv.com"))
        assertTrue(AdBlockEngine.shouldBlock("ads.zee5.com"))
        assertTrue(AdBlockEngine.shouldBlock("ad.mxplayer.in"))
        assertTrue(AdBlockEngine.shouldBlock("config.samsungads.com"))
        assertTrue(AdBlockEngine.shouldBlock("lgsmartad.com"))
    }

    @Test
    fun testDisableFlagsRespectUserToggles() {
        assertFalse(
            AdBlockEngine.shouldBlock(
                "aax-us-east.amazon-adsystem.com",
                ottAdBlockEnabled = true,
                primeVideoShieldEnabled = false
            )
        )
        assertTrue(
            AdBlockEngine.shouldBlock(
                "aax-us-east.amazon-adsystem.com",
                ottAdBlockEnabled = false,
                primeVideoShieldEnabled = true
            )
        )
        assertFalse(
            AdBlockEngine.shouldBlock(
                "ads.hotstar.com",
                ottAdBlockEnabled = false,
                primeVideoShieldEnabled = true
            )
        )
    }

    @Test
    fun testDnsQueryParsingAndSinkholeResponse() {
        val query = buildDnsQuery("mads.amazon-adsystem.com", LocalDnsProxy.TYPE_A)
        val parsed = LocalDnsProxy.parseDnsQuery(query)
        assertNotNull(parsed)
        assertEquals("mads.amazon-adsystem.com", parsed!!.domain)
        assertEquals(LocalDnsProxy.TYPE_A, parsed.qType)

        val response = LocalDnsProxy.buildBlockedDnsResponse(query, LocalDnsProxy.TYPE_A)
        assertNotNull(response)
        // QR=1 (response)
        assertTrue((response!![2].toInt() and 0x80) != 0)
        // RCODE=0 (NOERROR) for A sinkhole
        assertEquals(0, response[3].toInt() and 0x0F)
        // ANCOUNT=1
        assertEquals(1, response[7].toInt() and 0xFF)
        // Last 4 bytes must be 0.0.0.0
        val n = response.size
        assertEquals(0, response[n - 1].toInt())
        assertEquals(0, response[n - 2].toInt())
        assertEquals(0, response[n - 3].toInt())
        assertEquals(0, response[n - 4].toInt())
    }

    @Test
    fun testHttpsRecordReturnsNxDomain() {
        val query = buildDnsQuery("aax-eu.amazon-adsystem.com", 65) // HTTPS record type
        val response = LocalDnsProxy.buildBlockedDnsResponse(query, 65)
        assertNotNull(response)
        // RCODE=3 (NXDOMAIN)
        assertEquals(3, response!![3].toInt() and 0x0F)
        // ANCOUNT=0
        assertEquals(0, response[7].toInt() and 0xFF)
    }

    @Test
    fun testIpv4UdpPacketRoundTrip() {
        val srcIp = byteArrayOf(10, 255.toByte(), 255.toByte(), 2)
        val dstIp = byteArrayOf(10, 255.toByte(), 255.toByte(), 1)
        val payload = buildDnsQuery("ads.hotstar.com", LocalDnsProxy.TYPE_A)

        val packet = LocalDnsProxy.buildIpv4UdpResponsePacket(srcIp, dstIp, 54321, 53, payload)
        val parsed = LocalDnsProxy.parseIpv4UdpPacket(packet, packet.size)
        assertNotNull(parsed)
        assertEquals(54321, parsed!!.srcPort)
        assertEquals(53, parsed.dstPort)
        assertEquals("ads.hotstar.com", LocalDnsProxy.parseDnsQuery(parsed.payload)?.domain)
    }

    private fun buildDnsQuery(domain: String, qType: Int): ByteArray {
        val out = ByteArrayOutputStream()
        // Header (12 bytes)
        out.write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
        for (label in domain.split(".")) {
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0x00)
        out.write((qType shr 8) and 0xFF)
        out.write(qType and 0xFF)
        // QCLASS = IN (1)
        out.write(0x00)
        out.write(0x01)
        return out.toByteArray()
    }
}
