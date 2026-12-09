package com.appsentinel

import android.app.Application
import android.content.Context
import com.appsentinel.data.AppInfoRepository
import com.appsentinel.data.NetworkStatsRepository
import com.appsentinel.data.Prefs
import com.appsentinel.data.SentinelDatabase
import com.appsentinel.data.UsageRepository
import com.appsentinel.work.BackgroundScanWorker
import com.appsentinel.work.Notifier

class SentinelApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        Notifier.createChannels(this)
        BackgroundScanWorker.schedule(this)
    }
}

/** Tiny hand-rolled service locator: one instance of each repository per process. */
class AppGraph(context: Context) {
    val prefs = Prefs(context)
    val db: SentinelDatabase = SentinelDatabase.build(context)
    val apps = AppInfoRepository(context)
    val netStats = NetworkStatsRepository(context)
    val usage = UsageRepository(context)
}

val Context.graph: AppGraph
    get() = (applicationContext as SentinelApp).graph
