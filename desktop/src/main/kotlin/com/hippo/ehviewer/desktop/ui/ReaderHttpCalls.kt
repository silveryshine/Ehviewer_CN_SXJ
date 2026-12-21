package com.hippo.ehviewer.desktop.ui

import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import java.io.IOException

/** Track through response-body close, including calls made inside EhEngine. */
internal class ReaderHttpCalls(base: OkHttpClient) : EventListener(), AutoCloseable {
    val client: OkHttpClient = base.newBuilder().eventListener(this).build()
    private val active = mutableSetOf<Call>()
    private var closed = false

    override fun callStart(call: Call) {
        val cancel = synchronized(active) {
            if (!closed) active.add(call)
            closed
        }
        if (cancel) call.cancel()
    }

    override fun callEnd(call: Call) {
        synchronized(active) { active.remove(call) }
    }

    override fun callFailed(call: Call, ioe: IOException) = callEnd(call)

    override fun close() {
        val calls = synchronized(active) {
            closed = true
            active.toList().also { active.clear() }
        }
        calls.forEach { it.cancel() }
    }
}
