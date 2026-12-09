package com.appsentinel.monitor

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.HandlerThread
import android.provider.BaseColumns
import android.provider.MediaStore
import com.appsentinel.data.FileEvent
import com.appsentinel.data.Perms
import java.io.File

/**
 * Watches shared storage two ways:
 *
 *  1. **MediaStore** (needs media access): every file added, changed or deleted in shared storage, with
 *     the package that created it (`OWNER_PACKAGE_NAME`). This is real attribution, from the system.
 *  2. **inotify** via [FileObserver] (best with "All files access"): files being *opened* in DCIM,
 *     Pictures, Download, Documents... Android does not say which app opened a file, so these events
 *     are recorded as unattributed, together with the screen state and the app on screen at that moment.
 */
class StorageWatcher(
    private val context: Context,
    private val fg: ForegroundTracker,
    private val sink: (FileEvent) -> Unit,
) {
    private val thread = HandlerThread("sentinel-storage").apply { start() }
    private val handler = Handler(thread.looper)
    private val resolver = context.contentResolver
    private val filesUri: Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    // All state below is only touched on [thread].
    private var lastAdded = 0L
    private var lastModified = 0L
    private val seen = lru<String, Boolean>(4000)
    private val known = lru<Long, Pair<String, String?>>(5000)
    private val recentlyDeleted = lru<Long, Long>(500)
    private val recentOpens = lru<String, Long>(2000)
    private val recentWrites = lru<String, Long>(2000)
    private var openBudgetMinute = 0L
    private var openBudget = 0
    private val observers = ArrayList<FileObserver>()

    var deep = false
        private set

    private val scanRunnable = Runnable { scan() }

    private val mediaObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uris: Collection<Uri>, flags: Int) {
            if (flags and ContentResolver.NOTIFY_DELETE != 0) uris.forEach { onDeleted(it) }
            scheduleScan()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) = scheduleScan()
    }

    fun start() {
        val nowSec = System.currentTimeMillis() / 1000
        lastAdded = nowSec
        lastModified = nowSec
        handler.post { primeKnown() }
        listOf(
            filesUri,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        ).forEach { runCatching { resolver.registerContentObserver(it, true, mediaObserver) } }
        startFileObservers()
    }

    fun stop() {
        runCatching { resolver.unregisterContentObserver(mediaObserver) }
        observers.forEach { it.stopWatching() }
        observers.clear()
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }

    private fun scheduleScan() {
        handler.removeCallbacks(scanRunnable)
        handler.postDelayed(scanRunnable, 1_200)
    }

    /** Remember recent items so a later delete can be shown with its name and owner. */
    private fun primeKnown() {
        val proj = arrayOf(
            BaseColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        runCatching {
            resolver.query(filesUri, proj, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                var n = 0
                while (c.moveToNext() && n++ < 3000) {
                    known[c.getLong(0)] = ((c.getString(2) ?: "") + (c.getString(1) ?: "")) to c.getString(3)
                }
            }
        }
    }

    private fun scan() {
        val proj = arrayOf(
            BaseColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val sel = "${MediaStore.MediaColumns.DATE_ADDED} >= ? OR ${MediaStore.MediaColumns.DATE_MODIFIED} >= ?"
        val args = arrayOf(lastAdded.toString(), lastModified.toString())
        val now = System.currentTimeMillis()
        val nowSec = now / 1000
        val screenOff = !fg.screenOn()
        val onScreen = fg.currentForeground()
        runCatching {
            resolver.query(filesUri, proj, sel, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { c ->
                var maxAdded = lastAdded
                var maxModified = lastModified
                var emitted = 0
                while (c.moveToNext() && emitted < 200) {
                    val id = c.getLong(0)
                    val name = c.getString(1) ?: continue
                    val path = (c.getString(2) ?: "") + name
                    val owner = c.getString(3)
                    val added = c.getLong(4)
                    val modified = c.getLong(5)
                    maxAdded = maxOf(maxAdded, minOf(added, nowSec))
                    maxModified = maxOf(maxModified, minOf(modified, nowSec))
                    if (seen.put("$id:$modified", true) != null) continue
                    val kind = if (known.containsKey(id) || added < lastAdded) "modified" else "created"
                    known[id] = path to owner
                    if (owner == context.packageName) continue
                    sink(
                        FileEvent(
                            ts = now, kind = kind, path = path, ownerPkg = owner, source = SOURCE_MEDIA,
                            screenOff = screenOff, foregroundPkg = onScreen,
                        ),
                    )
                    emitted++
                }
                lastAdded = maxAdded
                lastModified = maxModified
            }
        }
    }

    private fun onDeleted(uri: Uri) {
        val id = runCatching { ContentUris.parseId(uri) }.getOrDefault(-1L)
        if (id < 0) return
        val now = System.currentTimeMillis()
        val prev = recentlyDeleted[id]
        if (prev != null && now - prev < 5_000) return // same delete reported for several URIs
        recentlyDeleted[id] = now
        val item = known.remove(id)
        sink(
            FileEvent(
                ts = now, kind = "deleted", path = item?.first ?: "media item #$id", ownerPkg = item?.second,
                source = SOURCE_MEDIA, screenOff = !fg.screenOn(), foregroundPkg = fg.currentForeground(),
            ),
        )
    }

    private fun startFileObservers() {
        val allFiles = Perms.hasAllFiles(context)
        deep = allFiles
        val root = Environment.getExternalStorageDirectory()
        val dirs = buildList {
            listOf(
                Environment.DIRECTORY_DCIM,
                Environment.DIRECTORY_PICTURES,
                Environment.DIRECTORY_MOVIES,
                Environment.DIRECTORY_MUSIC,
            ).forEach { add(Environment.getExternalStoragePublicDirectory(it)) }
            add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Camera"))
            add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots"))
            if (allFiles) {
                add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
                add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
                add(root)
            }
        }.filter { runCatching { it.isDirectory }.getOrDefault(false) }

        val mask = FileObserver.OPEN or FileObserver.CREATE or FileObserver.CLOSE_WRITE or
            FileObserver.MOVED_FROM or FileObserver.MOVED_TO
        for (dir in dirs) {
            val rel = dir.relativeToOrNull(root)?.path.orEmpty()
            val obs = object : FileObserver(dir, mask) {
                override fun onEvent(event: Int, path: String?) {
                    if (path == null) return
                    val type = event and ALL_EVENTS
                    handler.post { onInotify(rel, type, path) }
                }
            }
            runCatching { obs.startWatching() }.onSuccess { observers += obs }
        }
    }

    private fun onInotify(dirRel: String, type: Int, name: String) {
        if (name.startsWith(".")) return // temp / pending files
        val path = if (dirRel.isEmpty()) name else "$dirRel/$name"
        val now = System.currentTimeMillis()
        when (type) {
            // Creation and writes are reported (with owner) by MediaStore; only remember them here so the
            // media scanner reading a fresh file is not reported as an "open".
            FileObserver.CREATE, FileObserver.CLOSE_WRITE -> {
                recentWrites[path] = now
                return
            }
        }
        val kind = when (type) {
            FileObserver.OPEN -> "opened"
            FileObserver.MOVED_FROM -> "moved out"
            FileObserver.MOVED_TO -> "moved in"
            else -> return
        }
        if (type == FileObserver.OPEN) {
            recentWrites[path]?.let { if (now - it < 15_000) return }
            recentOpens[path]?.let { if (now - it < 30_000) return }
            recentOpens[path] = now
            val minute = now / 60_000
            if (minute != openBudgetMinute) {
                openBudgetMinute = minute
                openBudget = 0
            }
            if (++openBudget > 30) return // e.g. a gallery loading thumbnails
        }
        sink(
            FileEvent(
                ts = now, kind = kind, path = path, ownerPkg = null, source = SOURCE_INOTIFY,
                screenOff = !fg.screenOn(), foregroundPkg = fg.currentForeground(),
            ),
        )
    }

    companion object {
        const val SOURCE_MEDIA = "mediastore"
        const val SOURCE_INOTIFY = "inotify"

        private fun <K, V> lru(max: Int) = object : LinkedHashMap<K, V>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > max
        }
    }
}
