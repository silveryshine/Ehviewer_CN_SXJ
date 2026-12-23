package com.hippo.ehviewer.desktop.ui

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.coroutines.CoroutineContext

class ThumbnailDiskIndexTest {
    @get:Rule val tmp = TemporaryFolder()

    private class ManualDispatcher : CoroutineDispatcher() {
        val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        fun drain() {
            repeat(100) { (queue.removeFirstOrNull() ?: return).run() }
            fail("maintenance did not finish")
        }
    }

    private fun evictionRace(clear: Boolean) = runBlocking {
        val root = tmp.root.toPath()
        val dispatcher = ManualDispatcher()
        val scope = CoroutineScope(dispatcher)
        val gate = Mutex()
        val index = ThumbnailDiskIndex(root, gate, scope, 100L) { 10000L }
        try {
            gate.withLock { index.schedule() }
            dispatcher.drain()
            val files = (0..10).map { root.resolve(it.toString().padStart(64, '0') + ".img") }
            gate.withLock {
                files.forEach { file ->
                    Files.write(file, ByteArray(10))
                    index.accessed(file, written = true)
                }
            }
            // The maintenance coroutine yields after sorting, before the first deletion.
            dispatcher.queue.removeFirst().run()
            assertTrue(dispatcher.queue.isNotEmpty())
            gate.withLock {
                if (clear) {
                    index.reset()
                    files.forEach { Files.delete(it) }
                } else {
                    index.memoryHit(files[0])
                    // An external replacement is detected even without an index notification.
                    Files.setLastModifiedTime(files[1], FileTime.fromMillis(50000L))
                }
                Files.write(files[2], ByteArray(10) { 42 })
                index.accessed(files[2], written = true)
            }
            dispatcher.drain()
            assertArrayEquals(ByteArray(10) { 42 }, Files.readAllBytes(files[2]))
            if (clear) {
                assertEquals(1, files.count { Files.exists(it) })
            } else {
                assertEquals(9, files.count { Files.exists(it) })
                assertTrue(Files.exists(files[0]))
                assertTrue(Files.exists(files[1]))
                assertFalse(Files.exists(files[3]))
                assertFalse(Files.exists(files[4]))
            }
        } finally {
            scope.cancel()
        }
    }

    @Test fun evictionSkipsTouchedAndReplacedFiles() = evictionRace(clear = false)
    @Test fun clearInvalidatesPendingEvictionBeforeSameNameIsReused() = evictionRace(clear = true)
}
