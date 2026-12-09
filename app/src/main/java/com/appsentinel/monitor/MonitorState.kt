package com.appsentinel.monitor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class MonitorStatus(
    val dnsRunning: Boolean = false,
    val storageRunning: Boolean = false,
    val deepStorage: Boolean = false,
    val since: Long = 0,
    val lookups: Int = 0,
    val bgLookups: Int = 0,
    val trackerLookups: Int = 0,
    val blocked: Int = 0,
    val fileEvents: Int = 0,
    val upstream: String? = null,
    val warning: String? = null,
)

/** Live status of the monitors, shared between the service and the UI (same process). */
object MonitorState {
    private val _status = MutableStateFlow(MonitorStatus())
    val status: StateFlow<MonitorStatus> = _status.asStateFlow()

    fun update(transform: (MonitorStatus) -> MonitorStatus) = _status.update(transform)
}
