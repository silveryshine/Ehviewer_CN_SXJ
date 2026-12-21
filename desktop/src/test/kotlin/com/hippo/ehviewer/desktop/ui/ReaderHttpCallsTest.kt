package com.hippo.ehviewer.desktop.ui

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ReaderHttpCallsTest {
    @Test fun closingReaderCancelsOnlyItsOwnOpenResponseBody() = runBlocking {
        ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val worker = thread(isDaemon = true) {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val request = socket.getInputStream().bufferedReader()
                    while (!request.readLine().isNullOrEmpty()) Unit
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\na".toByteArray())
                    server.accept().use { download ->
                        download.soTimeout = 5000
                        val headers = download.getInputStream().bufferedReader()
                        while (!headers.readLine().isNullOrEmpty()) Unit
                        val out = download.getOutputStream()
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nb".toByteArray())
                        // Finish the background download only after the reading socket closes.
                        request.read()
                        out.write('c'.code)
                    }
                }
            }
            val base = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).readTimeout(5, TimeUnit.SECONDS).build()
            val calls = ReaderHttpCalls(base)
            val req = Request.Builder().url("http://127.0.0.1:${server.localPort}/").build()
            val reading = calls.client.newCall(req)
            val background = base.newCall(req)
            ReaderSession(this, 11, false, httpCalls = calls).use { session ->
                reading.execute().use { response ->
                    val input = response.body()!!.byteStream()
                    assertEquals('a'.code, input.read())
                    background.execute().use { download ->
                        val body = download.body()!!.byteStream()
                        assertEquals('b'.code, body.read())
                        session.close()
                        assertTrue(reading.isCanceled())
                        assertThrows(IOException::class.java) { input.read() }
                        assertFalse(background.isCanceled())
                        assertEquals('c'.code, body.read())
                    }
                    val late = calls.client.newCall(req)
                    assertThrows(IOException::class.java) { late.execute().close() }
                    assertTrue(late.isCanceled())
                }
            }
            worker.join(2000)
            assertFalse(worker.isAlive)
        }
    }
}
