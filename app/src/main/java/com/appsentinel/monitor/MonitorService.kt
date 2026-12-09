package com.appsentinel.monitor

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import androidx.core.content.ContextCompat
import com.appsentinel.MainActivity
import com.appsentinel.data.DnsEvent
import com.appsentinel.data.FileEvent
import com.appsentinel.data.Perms
import com.appsentinel.data.Tracker
import com.appsentinel.data.TrackerList
import com.appsentinel.graph
import com.appsentinel.work.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.text.NumberFormat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Hosts both monitors in one foreground service:
 *
 *  - **Network monitor**: a local-only VPN whose sole route is a fake DNS server address. Every app's
 *    DNS lookup arrives on the tun interface, is attributed to the app with
 *    [ConnectivityManager.getConnectionOwnerUid], logged, optionally blocked, and otherwise forwarded to
 *    the real network's DNS server. All other traffic bypasses the VPN untouched, and nothing leaves
 *    the device except the forwarded DNS query.
 *  - **Storage watcher**: see [StorageWatcher].
 */
class MonitorService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dnsQueue = Channel<DnsEvent>(4096, BufferOverflow.DROP_OLDEST)
    private val fileQueue = Channel<FileEvent>(4096, BufferOverflow.DROP_OLDEST)
    private lateinit var fg: ForegroundTracker
    private lateinit var cm: ConnectivityManager

    // --- network monitor state ---
    private var tun: ParcelFileDescriptor? = null
    @Volatile private var dnsLoop = false
    private var tunThread: Thread? = null
    private var forwardPool: ExecutorService? = null
    private val ipId = AtomicInteger()
    private val writeLock = Any()
    @Volatile private var upstreamCache: List<InetAddress> = emptyList()
    @Volatile private var upstreamTs = 0L

    // Only touched from the tun thread.
    private val recentLookups = object : LinkedHashMap<String, Long>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 2000
    }
    private val lastAlert = HashMap<String, Long>()
    private val screenOffWindow = HashMap<String, ArrayDeque<Long>>()

    // --- storage watcher state ---
    private var storage: StorageWatcher? = null

    override fun onCreate() {
        super.onCreate()
        fg = ForegroundTracker(this)
        cm = getSystemService(ConnectivityManager::class.java)
        scope.launch { drain(dnsQueue) { graph.db.dns().insertAll(it) } }
        scope.launch { drain(fileQueue) { graph.db.files().insertAll(it) } }
        scope.launch {
            while (isActive) {
                delay(20_000)
                refreshNotification()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            graph.prefs.update { it.copy(dnsWanted = false, storageWanted = false) }
            stopEverything()
            return START_NOT_STICKY
        }
        startInForeground()
        running = true
        if (intent?.action == SERVICE_INTERFACE) {
            // Started by the system (e.g. "Always-on VPN"): the user wants the network monitor.
            graph.prefs.update { it.copy(dnsWanted = true) }
        }
        if (intent?.action == ACTION_RESTART_STORAGE) stopStorage() // pick up newly granted permissions
        val s = graph.prefs.settings.value
        if (s.dnsWanted) startDns() else stopDns()
        if (s.storageWanted) startStorage() else stopStorage()
        if (tun == null && storage == null) {
            stopEverything()
            return START_NOT_STICKY
        }
        refreshNotification()
        return START_STICKY
    }

    override fun onRevoke() {
        stopDns()
        graph.prefs.update { it.copy(dnsWanted = false) }
        MonitorState.update { it.copy(warning = "The network monitor was turned off by the system or by another VPN app.") }
        if (storage == null) stopEverything() else refreshNotification()
    }

    override fun onDestroy() {
        stopDns()
        stopStorage()
        forwardPool?.shutdownNow()
        scope.cancel()
        running = false
        super.onDestroy()
    }

    private fun stopEverything() {
        stopDns()
        stopStorage()
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ------------------------------------------------------------------ foreground notification

    private fun startInForeground() {
        val n = Notifier.monitorNotification(this, statusText())
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Notifier.MONITOR_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notifier.MONITOR_ID, n)
        }
    }

    private fun refreshNotification() {
        if (!running) return
        Notifier.updateMonitor(this, statusText())
    }

    private fun statusText(): String {
        val s = MonitorState.status.value
        val nf = NumberFormat.getIntegerInstance()
        val parts = mutableListOf<String>()
        if (s.dnsRunning) {
            parts += "Network: ${nf.format(s.lookups)} lookups, ${nf.format(s.bgLookups)} in background" +
                if (s.blocked > 0) ", ${nf.format(s.blocked)} blocked" else ""
        }
        if (s.storageRunning) parts += "Storage: ${nf.format(s.fileEvents)} file events"
        return parts.joinToString("\n").ifEmpty { "Starting…" }
    }

    // ------------------------------------------------------------------ network monitor

    private fun startDns() {
        if (tun != null) return
        if (prepare(this) != null) {
            graph.prefs.update { it.copy(dnsWanted = false) }
            MonitorState.update { it.copy(warning = "Allow the VPN connection to start the network monitor.") }
            return
        }
        val builder = Builder()
            .setSession("AppSentinel network monitor")
            .addAddress(TUN_ADDR, 32)
            .addDnsServer(DNS_ADDR)
            .addRoute(DNS_ADDR, 32)
            .setMtu(9000)
            .setBlocking(false)
            .allowFamily(OsConstants.AF_INET)
            .allowFamily(OsConstants.AF_INET6)
            .setMetered(false)
            .setConfigureIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        // Our own forwarding sockets must not loop back into the tunnel.
        runCatching { builder.addDisallowedApplication(packageName) }
        val pfd = try {
            builder.establish()
        } catch (e: Exception) {
            Log.w(TAG, "establish failed", e)
            null
        }
        if (pfd == null) {
            MonitorState.update { it.copy(warning = "Android refused to start the VPN. Is another VPN active?") }
            return
        }
        tun = pfd
        forwardPool = Executors.newFixedThreadPool(8)
        dnsLoop = true
        upstreamTs = 0
        tunThread = thread(name = "sentinel-tun", isDaemon = true) { readLoop(pfd) }
        MonitorState.update {
            it.copy(
                dnsRunning = true,
                since = System.currentTimeMillis(),
                lookups = 0,
                bgLookups = 0,
                trackerLookups = 0,
                blocked = 0,
                warning = privateDnsWarning(),
            )
        }
    }

    private fun stopDns() {
        if (tun == null) return
        dnsLoop = false
        tunThread?.join(1_500)
        tunThread = null
        forwardPool?.shutdownNow()
        forwardPool = null
        runCatching { tun?.close() }
        tun = null
        MonitorState.update { it.copy(dnsRunning = false) }
    }

    private fun readLoop(pfd: ParcelFileDescriptor) {
        val tunFd = pfd.fileDescriptor
        val buf = ByteArray(32767)
        val pollFd = StructPollfd().apply {
            fd = tunFd
            events = OsConstants.POLLIN.toShort()
        }
        while (dnsLoop) {
            try {
                pollFd.revents = 0
                if (Os.poll(arrayOf(pollFd), 500) <= 0) continue
                val rev = pollFd.revents.toInt()
                if (rev and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL) != 0) break
                if (rev and OsConstants.POLLIN == 0) continue
                val len = Os.read(tunFd, buf, 0, buf.size)
                if (len > 0) handlePacket(buf, len)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) continue
                Log.w(TAG, "tun read failed", e)
                break
            } catch (e: Exception) {
                Log.w(TAG, "packet handling failed", e)
            }
        }
    }

    private fun handlePacket(buf: ByteArray, len: Int) {
        val pkt = Packets.parseUdp(buf, len) ?: return
        if (pkt.dstPort != 53) return
        val q = Packets.parseQuestion(pkt.payload) ?: return

        val uid = ownerUid(pkt)
        val key = graph.apps.keyForUid(uid)
        val pkgs = graph.apps.packagesForUid(uid)
        val screenOff = !fg.screenOn()
        val background = screenOff || pkgs.none { fg.isForeground(it) }
        val tracker = TrackerList.match(q.name, key)
        val s = graph.prefs.settings.value
        val block = (s.blockTrackers && tracker != null) || (background && key in s.bgBlocked)

        // Resolvers send A + AAAA (+ HTTPS) and retry; count one lookup per app+name per 3 s.
        val now = System.currentTimeMillis()
        val dedupeKey = "$uid|${q.name}"
        val prev = recentLookups[dedupeKey]
        if (prev == null || now - prev > 3_000) {
            recentLookups[dedupeKey] = now
            dnsQueue.trySend(
                DnsEvent(
                    ts = now, uid = uid, pkg = key, domain = q.name, qtype = q.qtype,
                    background = background, screenOff = screenOff, tracker = tracker?.company, blocked = block,
                ),
            )
            MonitorState.update {
                it.copy(
                    lookups = it.lookups + 1,
                    bgLookups = it.bgLookups + if (background) 1 else 0,
                    trackerLookups = it.trackerLookups + if (tracker != null) 1 else 0,
                    blocked = it.blocked + if (block) 1 else 0,
                )
            }
            if (background) checkAlerts(key, q.name, tracker, screenOff, block, now)
        }

        if (block) {
            writeTun(Packets.buildUdpReply(pkt, Packets.nxdomain(pkt.payload, q), ipId.incrementAndGet()))
        } else {
            forwardPool?.execute { forward(pkt) }
        }
    }

    private fun ownerUid(p: Packets.UdpPacket): Int = try {
        cm.getConnectionOwnerUid(
            OsConstants.IPPROTO_UDP,
            InetSocketAddress(InetAddress.getByAddress(p.srcIp), p.srcPort),
            InetSocketAddress(InetAddress.getByAddress(p.dstIp), p.dstPort),
        )
    } catch (e: Exception) {
        Process.INVALID_UID
    }

    private fun forward(pkt: Packets.UdpPacket) {
        for (server in upstreams()) {
            try {
                DatagramSocket().use { sock ->
                    protect(sock)
                    sock.soTimeout = 4_000
                    sock.send(DatagramPacket(pkt.payload, pkt.payload.size, InetSocketAddress(server, 53)))
                    val rb = ByteArray(8192)
                    val rp = DatagramPacket(rb, rb.size)
                    sock.receive(rp)
                    writeTun(Packets.buildUdpReply(pkt, rb.copyOf(rp.length), ipId.incrementAndGet()))
                }
                return
            } catch (_: IOException) {
                // try the next server
            }
        }
    }

    private fun writeTun(data: ByteArray) {
        val pfd = tun ?: return
        synchronized(writeLock) {
            try {
                Os.write(pfd.fileDescriptor, data, 0, data.size)
            } catch (_: Exception) {
            }
        }
    }

    /** The real network's DNS servers. Our own app is excluded from the VPN, so activeNetwork is the real one. */
    private fun upstreams(): List<InetAddress> {
        val now = SystemClock.elapsedRealtime()
        upstreamCache.let { if (it.isNotEmpty() && now - upstreamTs < 10_000) return it }
        val net = cm.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        val lp = if (net != null && caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true) {
            cm.getLinkProperties(net)
        } else {
            null
        }
        val fromNetwork = lp?.dnsServers.orEmpty().filter { it.hostAddress != DNS_ADDR }
        val list = fromNetwork.ifEmpty { FALLBACK_DNS }.take(3)
        upstreamCache = list
        upstreamTs = now
        val label = if (fromNetwork.isNotEmpty()) {
            "your network's DNS (${list.first().hostAddress})"
        } else {
            "fallback DNS (${list.first().hostAddress})"
        }
        MonitorState.update { it.copy(upstream = label) }
        return list
    }

    private fun privateDnsWarning(): String? {
        val net = cm.activeNetwork ?: return null
        val lp = cm.getLinkProperties(net) ?: return null
        return if (lp.isPrivateDnsActive && lp.privateDnsServerName != null) {
            "Private DNS is set to ${lp.privateDnsServerName}. Apps then use encrypted DNS that bypasses the " +
                "monitor. Set Private DNS to Automatic or Off in Settings to see lookups."
        } else {
            null
        }
    }

    // ------------------------------------------------------------------ real-time alerts

    private fun checkAlerts(pkg: String, domain: String, tracker: Tracker?, screenOff: Boolean, blocked: Boolean, now: Long) {
        if (!graph.prefs.settings.value.realtimeAlerts) return
        if (pkg.startsWith("uid:") || graph.apps.isSystem(pkg)) return
        val label = graph.apps.label(pkg)
        if (tracker != null) {
            alertOnce("$pkg|tracker", 6 * HOUR, pkg, 2) {
                "$label contacted ${tracker.company} in the background" to buildString {
                    append(domain).append(" (").append(tracker.category.lowercase()).append(")")
                    if (screenOff) append(" while your screen was off")
                    if (blocked) append(". The lookup was blocked.") else append(".")
                }
            }
        }
        if (screenOff) {
            val q = screenOffWindow.getOrPut(pkg) { ArrayDeque() }
            q.addLast(now)
            while (q.isNotEmpty() && now - q.first() > 10 * MINUTE) q.removeFirst()
            if (q.size >= 40) {
                alertOnce("$pkg|burst", 3 * HOUR, pkg, 2) {
                    "$label is busy while your screen is off" to
                        "${q.size} network lookups in the last 10 minutes with the screen off."
                }
            }
        }
    }

    private fun alertOnce(key: String, intervalMs: Long, pkg: String, severity: Int, build: () -> Pair<String, String>) {
        val now = System.currentTimeMillis()
        val last = lastAlert[key]
        if (last != null && now - last < intervalMs) return
        lastAlert[key] = now
        val (title, message) = build()
        scope.launch { Notifier.alert(this@MonitorService, pkg, severity, title, message) }
    }

    // ------------------------------------------------------------------ storage watcher

    private fun startStorage() {
        if (storage != null) return
        if (!Perms.hasMediaRead(this)) {
            MonitorState.update { it.copy(warning = "Allow media access to watch shared storage.") }
            return
        }
        val w = StorageWatcher(this, fg) { ev ->
            fileQueue.trySend(ev)
            MonitorState.update { it.copy(fileEvents = it.fileEvents + 1) }
        }
        w.start()
        storage = w
        MonitorState.update { it.copy(storageRunning = true, deepStorage = w.deep, fileEvents = 0) }
    }

    private fun stopStorage() {
        storage?.stop()
        storage = null
        MonitorState.update { it.copy(storageRunning = false) }
    }

    private suspend fun <T> drain(ch: Channel<T>, sink: suspend (List<T>) -> Unit) {
        val batch = ArrayList<T>()
        for (first in ch) {
            batch += first
            while (true) batch += ch.tryReceive().getOrNull() ?: break
            try {
                sink(ArrayList(batch))
            } catch (e: Exception) {
                Log.w(TAG, "db write failed", e)
            }
            batch.clear()
            delay(400)
        }
    }

    companion object {
        private const val TAG = "MonitorService"
        private const val TUN_ADDR = "10.111.222.1"
        const val DNS_ADDR = "10.111.222.53"
        const val ACTION_SYNC = "com.appsentinel.action.SYNC"
        const val ACTION_STOP = "com.appsentinel.action.STOP"
        const val ACTION_RESTART_STORAGE = "com.appsentinel.action.RESTART_STORAGE"
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private val FALLBACK_DNS: List<InetAddress> = listOf(
            InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)),
            InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)),
        )

        @Volatile var running = false
            private set

        /** Brings the service in line with the saved settings (start or stop each monitor). */
        fun sync(ctx: Context) {
            val s = ctx.graph.prefs.settings.value
            if (s.dnsWanted || s.storageWanted) {
                ContextCompat.startForegroundService(
                    ctx, Intent(ctx, MonitorService::class.java).setAction(ACTION_SYNC),
                )
            } else if (running) {
                ctx.startService(Intent(ctx, MonitorService::class.java).setAction(ACTION_STOP))
            }
        }

        fun restartStorage(ctx: Context) {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, MonitorService::class.java).setAction(ACTION_RESTART_STORAGE),
            )
        }
    }
}
