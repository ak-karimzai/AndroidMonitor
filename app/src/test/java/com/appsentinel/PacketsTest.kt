package com.appsentinel

import com.appsentinel.data.TrackerList
import com.appsentinel.monitor.Packets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketsTest {

    private fun dnsQuery(name: String, qtype: Int = 1): ByteArray {
        val out = ArrayList<Byte>()
        fun u16(v: Int) {
            out += (v ushr 8).toByte()
            out += v.toByte()
        }
        u16(0x1234) // id
        u16(0x0100) // RD
        u16(1); u16(0); u16(0); u16(0)
        name.split('.').forEach { label ->
            out += label.length.toByte()
            label.forEach { out += it.code.toByte() }
        }
        out += 0.toByte()
        u16(qtype)
        u16(1)
        return out.toByteArray()
    }

    private fun ipv4Udp(src: ByteArray, dst: ByteArray, sport: Int, dport: Int, payload: ByteArray): ByteArray {
        val p = ByteArray(28 + payload.size)
        p[0] = 0x45
        p[2] = ((p.size) ushr 8).toByte(); p[3] = p.size.toByte()
        p[8] = 64; p[9] = 17
        System.arraycopy(src, 0, p, 12, 4)
        System.arraycopy(dst, 0, p, 16, 4)
        p[20] = (sport ushr 8).toByte(); p[21] = sport.toByte()
        p[22] = (dport ushr 8).toByte(); p[23] = dport.toByte()
        val ulen = 8 + payload.size
        p[24] = (ulen ushr 8).toByte(); p[25] = ulen.toByte()
        System.arraycopy(payload, 0, p, 28, payload.size)
        return p
    }

    private val app = byteArrayOf(10, 111, 222.toByte(), 1)
    private val dns = byteArrayOf(10, 111, 222.toByte(), 53)

    /** One's-complement sum; a correct checksum makes the folded sum 0xFFFF. */
    private fun onesSum(b: ByteArray, off: Int, len: Int, initial: Long = 0): Long {
        var sum = initial
        var i = off
        while (i + 1 < off + len) {
            sum += Packets.u16(b, i); i += 2
        }
        if (i < off + len) sum += (b[i].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum
    }

    @Test
    fun parsesQueryFromTunPacket() {
        val pkt = Packets.parseUdp(ipv4Udp(app, dns, 40000, 53, dnsQuery("Example.COM")), 28 + dnsQuery("Example.COM").size)
        assertNotNull(pkt)
        assertEquals(53, pkt!!.dstPort)
        assertEquals(40000, pkt.srcPort)
        val q = Packets.parseQuestion(pkt.payload)
        assertNotNull(q)
        assertEquals("example.com", q!!.name)
        assertEquals(1, q.qtype)
        assertEquals(0x1234, q.id)
    }

    @Test
    fun replyHasSwappedAddressesAndValidChecksums() {
        val query = dnsQuery("example.com")
        val pkt = Packets.parseUdp(ipv4Udp(app, dns, 40000, 53, query), 28 + query.size)!!
        val answer = query.copyOf().also { it[2] = 0x81.toByte(); it[3] = 0x80.toByte() }
        val r = Packets.buildUdpReply(pkt, answer, ipId = 7)

        assertEquals(28 + answer.size, Packets.u16(r, 2))
        assertTrue(r.copyOfRange(12, 16).contentEquals(dns))
        assertTrue(r.copyOfRange(16, 20).contentEquals(app))
        assertEquals(53, Packets.u16(r, 20))
        assertEquals(40000, Packets.u16(r, 22))
        assertEquals(0xFFFF, onesSum(r, 0, 20).toInt())
        val pseudo = onesSum(r, 12, 8) + 17 + (8 + answer.size)
        assertEquals(0xFFFF, onesSum(r, 20, 8 + answer.size, pseudo).toInt())
    }

    @Test
    fun nxdomainKeepsQuestionAndSetsRcode() {
        val query = dnsQuery("ads.example.net", 28)
        val q = Packets.parseQuestion(query)!!
        val r = Packets.nxdomain(query, q)
        val flags = Packets.u16(r, 2)
        assertTrue(flags and 0x8000 != 0) // response
        assertEquals(3, flags and 0xF) // NXDOMAIN
        assertTrue(flags and 0x0100 != 0) // RD preserved
        assertEquals(1, Packets.u16(r, 4))
        assertEquals(0, Packets.u16(r, 6))
        assertEquals("ads.example.net", Packets.parseQuestion(r.also { it[2] = 0; it[3] = 0 })!!.name)
    }

    @Test
    fun rejectsNonDnsAndGarbage() {
        assertNull(Packets.parseUdp(ByteArray(10), 10))
        assertNull(Packets.parseQuestion(ByteArray(12)))
        val tcp = ipv4Udp(app, dns, 40000, 53, dnsQuery("a.b")).also { it[9] = 6 }
        assertNull(Packets.parseUdp(tcp, tcp.size))
    }

    @Test
    fun trackerMatchingBySuffixAndFirstParty() {
        assertEquals("Google", TrackerList.match("region1.app-measurement.com", "com.example.game")?.company)
        assertNull(TrackerList.match("region1.app-measurement.com", "com.google.android.youtube"))
        assertEquals("AppsFlyer", TrackerList.match("t.appsflyer.com.", "com.shop")?.company)
        assertNull(TrackerList.match("example.com", "com.shop"))
        assertNull(TrackerList.match("notappsflyer.com", "com.shop"))
    }
}
