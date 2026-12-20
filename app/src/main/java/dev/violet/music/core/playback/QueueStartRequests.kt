package dev.violet.music.core.playback

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** The app's controller and player service share a process. Pass a token, not a large Binder payload. */
internal object QueueStartRequests {
    private val requests = ConcurrentHashMap<String, Request>()

    class Request(val ids: List<String>, val startIndex: Int?, val shuffle: Boolean) {
        private val cancelled = AtomicBoolean()
        val isCancelled: Boolean get() = cancelled.get()

        fun cancel() {
            cancelled.set(true)
        }
    }

    fun add(request: Request): String = UUID.randomUUID().toString().also { requests[it] = request }

    fun take(token: String?): Request? = token?.let(requests::remove)

    fun remove(token: String, request: Request) {
        request.cancel()
        requests.remove(token, request)
    }
}
