package dev.violet.music.core.playback

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class PlaybackCheckpointStore @Inject constructor(@ApplicationContext context: Context) {
    private class Update(val checkpoint: PlaybackCheckpoint?)

    private val file = AtomicFile(File(context.noBackupFilesDir, "playback-checkpoint"))
    private val pending = MutableStateFlow<Update?>(null)
    private val fileLock = Mutex()

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            pending.filterNotNull().collect { update ->
                fileLock.withLock {
                    if (save(update.checkpoint)) pending.compareAndSet(update, null)
                }
            }
        }
    }

    internal fun checkpoint(value: PlaybackCheckpoint?) {
        pending.value = Update(value)
    }

    internal suspend fun read(): PlaybackCheckpoint? = withContext(Dispatchers.IO) {
        fileLock.withLock {
            val update = pending.value
            if (update != null) return@withLock update.checkpoint
            try {
                DataInputStream(file.openRead().buffered()).use(PlaybackCheckpointCodec::read)
            } catch (_: IOException) {
                null
            }
        }
    }

    private fun save(checkpoint: PlaybackCheckpoint?): Boolean {
        val output = try {
            file.startWrite()
        } catch (_: IOException) {
            return false
        }
        return try {
            val buffered = DataOutputStream(output.buffered())
            PlaybackCheckpointCodec.write(buffered, checkpoint)
            buffered.flush()
            file.finishWrite(output)
            true
        } catch (_: IOException) {
            file.failWrite(output)
            false
        }
    }
}
