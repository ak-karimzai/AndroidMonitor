package com.appsentinel.ui

import android.app.Application
import android.app.usage.UsageStats
import android.os.Process
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.appsentinel.data.AppProfile
import com.appsentinel.data.AppReport
import com.appsentinel.data.DnsAppStats
import com.appsentinel.data.DnsTick
import com.appsentinel.data.DomainCount
import com.appsentinel.data.FileEvent
import com.appsentinel.data.FileTick
import com.appsentinel.data.NetUsage
import com.appsentinel.data.Perms
import com.appsentinel.data.Settings
import com.appsentinel.data.TimeBucket
import com.appsentinel.graph
import com.appsentinel.monitor.MonitorService
import com.appsentinel.monitor.MonitorState
import com.appsentinel.risk.RiskEngine
import com.appsentinel.ui.components.StackPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

enum class Range(val label: String, val windowLabel: String, val ms: Long, val bins: Int) {
    DAY_1("24 hours", "24 hours", DAY, 12),
    WEEK("7 days", "7 days", 7 * DAY, 7),
}

data class ScanState(
    val loading: Boolean = false,
    val range: Range = Range.DAY_1,
    val reports: List<AppReport> = emptyList(),
    val series: List<TimeBucket> = emptyList(),
    val updatedAt: Long = 0,
)

data class DetailState(
    val pkg: String,
    val loading: Boolean = true,
    val report: AppReport? = null,
    val start: Long = 0,
    val end: Long = 0,
    val sessions: List<LongRange> = emptyList(),
    val ticks: List<DnsTick> = emptyList(),
    val net: List<TimeBucket> = emptyList(),
    val domains: List<DomainCount> = emptyList(),
    val files: List<FileEvent> = emptyList(),
)

class SentinelViewModel(app: Application) : AndroidViewModel(app) {
    private val g = app.graph

    val settings: StateFlow<Settings> = g.prefs.settings
    val monitor = MonitorState.status

    private val _scan = MutableStateFlow(ScanState())
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    private val _detail = MutableStateFlow<DetailState?>(null)
    val detail: StateFlow<DetailState?> = _detail.asStateFlow()

    private val _hasUsage = MutableStateFlow(Perms.hasUsageAccess(app))
    val hasUsage: StateFlow<Boolean> = _hasUsage.asStateFlow()

    val dnsEvents = g.db.dns().latest(500).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val fileEvents = g.db.files().latest(500).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val alerts = g.db.alerts().latest(30).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val ticker = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val dnsPerMinute: StateFlow<List<StackPoint>> = ticker.flatMapLatest { now ->
        val start = (now / MINUTE) * MINUTE - 29 * MINUTE
        g.db.dns().ticksSince(start).map { bucketDns(it, start) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val filesPerHour: StateFlow<List<StackPoint>> = ticker.flatMapLatest { now ->
        val start = (now / HOUR) * HOUR - 23 * HOUR
        g.db.files().ticksSince(start).map { bucketFiles(it, start) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var refreshJob: Job? = null

    fun onResume() {
        val had = _hasUsage.value
        _hasUsage.value = Perms.hasUsageAccess(getApplication())
        if (_hasUsage.value && (!had || _scan.value.updatedAt == 0L ||
                System.currentTimeMillis() - _scan.value.updatedAt > 60_000)
        ) {
            refresh()
        }
    }

    fun setRange(range: Range) = refresh(range)

    fun refresh(range: Range = _scan.value.range) {
        if (!_hasUsage.value) return
        refreshJob?.cancel()
        _scan.update { it.copy(loading = true, range = range) }
        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val start = now - range.ms
            val profiles = g.apps.loadProfiles(force = true)
            val net = g.netStats.perUid(start, now)
            val usage = g.usage.aggregate(start, now)
            val dns = g.db.dns().statsSince(start).associateBy { it.pkg }
            val files = g.db.files().ownersSince(start).associate { it.pkg to it.n }
            val reports = profiles
                .map { p -> buildReport(p, net[p.uid] ?: NetUsage(), usage[p.pkg], start, dns[p.pkg], files[p.pkg] ?: 0, range) }
                .sortedWith(compareByDescending<AppReport> { it.risk.score }.thenByDescending { it.net.bg })
            val series = g.netStats.deviceSeries(start, now, range.bins, Process.myUid())
            _scan.value = ScanState(loading = false, range = range, reports = reports, series = series, updatedAt = now)
            _detail.value?.let { d -> reports.find { it.profile.pkg == d.pkg }?.let { r -> _detail.update { it?.copy(report = r) } } }
        }
    }

    private fun buildReport(
        p: AppProfile, net: NetUsage, us: UsageStats?, start: Long, dns: DnsAppStats?, files: Int, range: Range,
    ): AppReport {
        val lastUsed = us?.lastTimeVisible ?: 0L
        val used = us != null && (us.totalTimeVisible > 0 || us.lastTimeVisible >= start)
        return AppReport(
            profile = p, net = net, lastUsed = lastUsed, usedInWindow = used, dns = dns, filesCreated = files,
            risk = RiskEngine.evaluate(p, net, range.windowLabel, used, dns, files),
        )
    }

    fun openDetail(pkg: String) {
        val known = _scan.value.reports.find { it.profile.pkg == pkg }
        _detail.value = DetailState(pkg = pkg, loading = true, report = known)
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val start = now - DAY
            val report = known ?: g.apps.loadProfiles().find { it.pkg == pkg }?.let { p ->
                val net = g.netStats.perUid(start, now)[p.uid] ?: NetUsage()
                val dns = g.db.dns().statsSince(start).find { it.pkg == pkg }
                val files = g.db.files().ownersSince(start).find { it.pkg == pkg }?.n ?: 0
                buildReport(p, net, g.usage.aggregate(start, now)[pkg], start, dns, files, Range.DAY_1)
            }
            val uid = report?.profile?.uid ?: pkg.removePrefix("uid:").toIntOrNull()
            _detail.value = DetailState(
                pkg = pkg,
                loading = false,
                report = report,
                start = start,
                end = now,
                sessions = g.usage.sessions(start, now, pkg)[pkg].orEmpty(),
                ticks = g.db.dns().ticksFor(pkg, start),
                net = if (uid != null && uid >= 0) g.netStats.uidSeries(uid, start, now, 12) else emptyList(),
                domains = g.db.dns().domainsFor(pkg, now - 7 * DAY),
                files = g.db.files().forOwner(pkg, 30),
            )
        }
    }

    fun label(pkg: String): String = g.apps.label(pkg)

    // ---- settings / monitors ----

    fun setDnsMonitor(on: Boolean) {
        g.prefs.update { it.copy(dnsWanted = on) }
        MonitorState.update { it.copy(warning = null) }
        MonitorService.sync(getApplication())
    }

    fun setStorageWatch(on: Boolean) {
        g.prefs.update { it.copy(storageWanted = on) }
        MonitorState.update { it.copy(warning = null) }
        MonitorService.sync(getApplication())
    }

    /** Restart the storage watcher so it picks up newly granted storage permissions. */
    fun restartStorageWatch() {
        if (!settings.value.storageWanted) return
        MonitorState.update { it.copy(warning = null) }
        MonitorService.restartStorage(getApplication())
    }

    fun setBlockTrackers(on: Boolean) = g.prefs.update { it.copy(blockTrackers = on) }
    fun setRealtimeAlerts(on: Boolean) = g.prefs.update { it.copy(realtimeAlerts = on) }
    fun setShowSystem(on: Boolean) = g.prefs.update { it.copy(showSystem = on) }
    fun setAutoStart(on: Boolean) = g.prefs.update { it.copy(autoStart = on) }

    fun setBgBlocked(pkg: String, blocked: Boolean) = g.prefs.update {
        it.copy(bgBlocked = if (blocked) it.bgBlocked + pkg else it.bgBlocked - pkg)
    }

    // ---- bucketing for live charts ----

    private fun bucketDns(ticks: List<DnsTick>, start: Long): List<StackPoint> {
        val n = 30
        val fg = IntArray(n)
        val bg = IntArray(n)
        ticks.forEach {
            val i = ((it.ts - start) / MINUTE).toInt()
            if (i in 0 until n) if (it.background) bg[i]++ else fg[i]++
        }
        return (0 until n).map { i ->
            val t = start + i * MINUTE
            StackPoint(
                label = formatClock(t), fg = fg[i].toFloat(), bg = bg[i].toFloat(),
                detail = "${formatClock(t)} · ${fg[i]} in use · ${bg[i]} background lookups",
            )
        }
    }

    private fun bucketFiles(ticks: List<FileTick>, start: Long): List<StackPoint> {
        val n = 24
        val on = IntArray(n)
        val off = IntArray(n)
        ticks.forEach {
            val i = ((it.ts - start) / HOUR).toInt()
            if (i in 0 until n) if (it.screenOff) off[i]++ else on[i]++
        }
        return (0 until n).map { i ->
            val t = start + i * HOUR
            StackPoint(
                label = formatClock(t), fg = on[i].toFloat(), bg = off[i].toFloat(),
                detail = "${formatClock(t)}–${formatClock(t + HOUR)} · ${on[i]} screen on · ${off[i]} screen off",
            )
        }
    }
}
