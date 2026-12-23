package com.github.andreyasadchy.xtra.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.github.andreyasadchy.xtra.model.VideoPosition
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.tokenPrefs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// One explicitly selected document per Twitch account. No OAuth credentials in the file.
object WatchSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val revision = MutableStateFlow(0L)
    val changes: kotlinx.coroutines.flow.StateFlow<Long> = revision
    private val lock = Any()
    private const val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    fun user(c: Context) = c.tokenPrefs().getString(C.USER_ID, null)?.takeIf { it.matches(Regex("[0-9]+")) }
    private fun store(c: Context, id: String) = c.getSharedPreferences("vod_sync_"+id, 0)
    fun linked(c: Context, id: String) = store(c,id).contains("uri")
    fun status(c: Context, id: String) = store(c,id).getString("status", null)
    private fun signal() { revision.value = revision.value + 1 }
    private fun local(c: Context, id: String) = ResumeFile.decode(store(c,id).getString("data",null) ?: ResumeFile.empty(id),id)

    fun positions(c: Context): List<VideoPosition>? = synchronized(lock) {
        val id = user(c) ?: return null
        if (!store(c,id).contains("data")) return null
        local(c,id).filterValues { it.ms >= 0 }.entries.sortedByDescending { it.value.time }
            .map { VideoPosition(it.key, it.value.ms) }
    }

    fun save(c: Context, item: VideoPosition?, removeId: Long? = null): Boolean {
        val id = user(c) ?: return false
        synchronized(lock) {
            val prefs = store(c,id)
            if (!prefs.contains("data")) return false
            val rows = local(c,id)
            val now = System.currentTimeMillis()
            if (removeId != null) rows[removeId] = Mark(now, -1)
            else if (item == null) rows.keys.toList().forEach { rows[it] = Mark(now,-1) }
            else rows[item.id] = Mark(now,item.position.coerceAtLeast(0))
            prefs.edit().putString("data",ResumeFile.encode(id,rows)).apply()
            signal()
        }
        refresh(c)
        return true
    }

    fun unlink(c: Context,id: String) {
        synchronized(lock) {
            val prefs = store(c,id)
            val uri = prefs.getString("uri",null) ?: return
            prefs.edit().remove("uri").remove("status").apply()
            runCatching { c.contentResolver.releasePersistableUriPermission(Uri.parse(uri),flags) }
            signal()
        }
    }

    fun refresh(c: Context): Job? {
        val id = user(c) ?: return null
        val app = c.applicationContext
        val uri = store(app,id).getString("uri",null) ?: return null
        return scope.launch { sync(app,id,Uri.parse(uri),false,false) }
    }

    suspend fun sync(c: Context,id: String,uri: Uri,link: Boolean,create: Boolean): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val prefs = store(c,id)
            fun valid() = user(c)==id && (link || prefs.getString("uri",null)==uri.toString())
            if (!valid()) return@withLock false
            try {
                val resolver = c.contentResolver
                val source = requireNotNull(resolver.openInputStream(uri)).bufferedReader().use { reader ->
                    val text = StringBuilder()
                    val buf = CharArray(8192)
                    while (true) {
                        val n = reader.read(buf)
                        if (n < 0) break
                        require(text.length+n <= 4000000)
                        text.append(buf,0,n)
                    }
                    text.toString()
                }
                val remote = ResumeFile.decode(if (create && source.isEmpty()) ResumeFile.empty(id) else source,id)
                val combined = synchronized(lock) { ResumeFile.merge(remote,local(c,id)) }
                val output = ResumeFile.encode(id,combined)
                if (!valid()) return@withLock false
                if (link) resolver.takePersistableUriPermission(uri,flags)
                if (output != source) {
                    requireNotNull(resolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(output) }
                }
                synchronized(lock) {
                    if (!valid()) return@withLock false
                    val latest = ResumeFile.merge(combined,local(c,id))
                    prefs.edit().putString("data",ResumeFile.encode(id,latest))
                        .putString("uri",uri.toString()).putString("status","Last sync " +
                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date())).apply()
                    signal()
                }
                true
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (valid()) prefs.edit().putString("status","Sync failed. Check the file and connection.").apply()
                false
            }
        }
    }
}
