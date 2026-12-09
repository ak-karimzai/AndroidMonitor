package com.appsentinel.monitor

/** Minimal IPv4/UDP/DNS parsing and building: just enough to proxy DNS through the tun interface. */
object Packets {

    class UdpPacket(
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val payload: ByteArray,
    )

    class DnsQuestion(val id: Int, val name: String, val qtype: Int, val end: Int)

    fun u16(b: ByteArray, off: Int): Int = ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun put16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 8).toByte()
        b[off + 1] = v.toByte()
    }

    /** Parses an IPv4 UDP datagram. Anything else (IPv6, TCP, fragments) returns null. */
    fun parseUdp(buf: ByteArray, len: Int): UdpPacket? {
        if (len < 28) return null
        if ((buf[0].toInt() ushr 4) and 0xF != 4) return null
        val ihl = (buf[0].toInt() and 0xF) * 4
        if (ihl < 20 || buf[9].toInt() != 17) return null
        val fragment = u16(buf, 6) and 0x3FFF // more-fragments flag or offset
        if (fragment != 0) return null
        val total = minOf(u16(buf, 2), len)
        if (total < ihl + 8) return null
        val udpLen = u16(buf, ihl + 4)
        val start = ihl + 8
        val end = minOf(total, ihl + udpLen)
        if (end <= start) return null
        return UdpPacket(
            srcIp = buf.copyOfRange(12, 16),
            dstIp = buf.copyOfRange(16, 20),
            srcPort = u16(buf, ihl),
            dstPort = u16(buf, ihl + 2),
            payload = buf.copyOfRange(start, end),
        )
    }

    /** Wraps [data] in an IPv4/UDP reply to [query] (addresses and ports swapped). */
    fun buildUdpReply(query: UdpPacket, data: ByteArray, ipId: Int): ByteArray {
        val total = 28 + data.size
        val p = ByteArray(total)
        p[0] = 0x45
        put16(p, 2, total)
        put16(p, 4, ipId and 0xFFFF)
        put16(p, 6, 0x4000) // don't fragment
        p[8] = 64
        p[9] = 17
        System.arraycopy(query.dstIp, 0, p, 12, 4)
        System.arraycopy(query.srcIp, 0, p, 16, 4)
        put16(p, 10, checksum(p, 0, 20, 0))
        put16(p, 20, query.dstPort)
        put16(p, 22, query.srcPort)
        put16(p, 24, 8 + data.size)
        System.arraycopy(data, 0, p, 28, data.size)
        // UDP checksum over the pseudo-header + UDP header + data.
        var pseudo = 0
        for (i in 12 until 20 step 2) pseudo += u16(p, i)
        pseudo += 17 + 8 + data.size
        val cs = checksum(p, 20, 8 + data.size, pseudo)
        put16(p, 26, if (cs == 0) 0xFFFF else cs)
        return p
    }

    private fun checksum(b: ByteArray, off: Int, len: Int, initial: Int): Int {
        var sum = initial.toLong()
        var i = off
        val end = off + len
        while (i + 1 < end) {
            sum += u16(b, i)
            i += 2
        }
        if (i < end) sum += (b[i].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv().toInt() and 0xFFFF
    }

    /** Reads the first question of a DNS query. */
    fun parseQuestion(d: ByteArray): DnsQuestion? {
        if (d.size < 17) return null
        if (u16(d, 2) and 0x8000 != 0) return null // a response, not a query
        if (u16(d, 4) < 1) return null
        var i = 12
        val sb = StringBuilder()
        while (true) {
            if (i >= d.size) return null
            val l = d[i].toInt() and 0xFF
            i++
            if (l == 0) break
            if (l and 0xC0 != 0 || i + l > d.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (k in 0 until l) sb.append((d[i + k].toInt() and 0xFF).toChar())
            i += l
            if (sb.length > 253) return null
        }
        if (i + 4 > d.size) return null
        return DnsQuestion(u16(d, 0), sb.toString().lowercase(), u16(d, i), i + 4)
    }

    /** NXDOMAIN answer for a blocked lookup (header + the original question only). */
    fun nxdomain(query: ByteArray, q: DnsQuestion): ByteArray {
        val r = query.copyOf(q.end)
        val flags = u16(query, 2)
        // QR=1, keep opcode + RD, RA=1, RCODE=3 (name does not exist)
        put16(r, 2, 0x8000 or (flags and 0x7900) or 0x0080 or 0x0003)
        put16(r, 4, 1)
        put16(r, 6, 0)
        put16(r, 8, 0)
        put16(r, 10, 0)
        return r
    }

    fun qtypeName(t: Int): String = when (t) {
        1 -> "A"
        5 -> "CNAME"
        12 -> "PTR"
        15 -> "MX"
        16 -> "TXT"
        28 -> "AAAA"
        33 -> "SRV"
        64 -> "SVCB"
        65 -> "HTTPS"
        else -> "TYPE$t"
    }
}
