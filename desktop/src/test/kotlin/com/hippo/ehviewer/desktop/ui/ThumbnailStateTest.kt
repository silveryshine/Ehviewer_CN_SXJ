package com.hippo.ehviewer.desktop.ui

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.*
import org.jetbrains.skia.Surface
import org.junit.Assert.*
import org.junit.Test

class ThumbnailStateTest {
    // Run the real remember/LaunchedEffect lifecycle without opening a desktop window.
    private class EmptyApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun remove(index: Int, count: Int) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun onClear() {}
    }

    @Test fun reusedCellResetsImmediatelyIgnoresLateResultAndRetriesFailure() = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val composition = Composition(EmptyApplier(), recomposer)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val url = mutableStateOf("ready")
        val image = Surface.makeRasterN32Premul(1, 1).use { surface ->
            surface.makeImageSnapshot().use { it.toComposeImageBitmap() }
        }
        val release = CompletableDeferred<Unit>()
        val slowStarted = CompletableDeferred<Unit>()
        val slowFinished = CompletableDeferred<Unit>()
        val retry = CompletableDeferred<Unit>()
        var attempts = 0
        var observed: ThumbnailState? = null
        suspend fun advanceUntil(condition: () -> Boolean) {
            withTimeout(5000) {
                do {
                    Snapshot.sendApplyNotifications()
                    clock.sendFrame(System.nanoTime())
                    delay(1)
                } while (!condition())
            }
        }
        try {
            composition.setContent {
                val state = rememberThumbnail(url.value) { key ->
                    when (key) {
                        "ready" -> image
                        "slow" -> {
                            slowStarted.complete(Unit)
                            withContext(NonCancellable) { release.await() }
                            slowFinished.complete(Unit)
                            image
                        }
                        else -> if (++attempts == 1) null else {
                            retry.await()
                            image
                        }
                    }
                }
                SideEffect { observed = state }
            }
            advanceUntil { observed is ThumbnailState.Ready }
            url.value = "slow"
            advanceUntil { slowStarted.isCompleted }
            assertSame(ThumbnailState.Loading, observed)
            url.value = "retry"
            advanceUntil { observed is ThumbnailState.Failed }
            release.complete(Unit)
            advanceUntil { slowFinished.isCompleted }
            advanceUntil { !recomposer.hasPendingWork }
            val failed = observed as ThumbnailState.Failed
            failed.retry()
            advanceUntil { attempts == 2 }
            assertSame(ThumbnailState.Loading, observed)
            retry.complete(Unit)
            advanceUntil { observed is ThumbnailState.Ready }
            assertSame(image, (observed as ThumbnailState.Ready).bitmap)
            assertEquals(2, attempts)
        } finally {
            release.complete(Unit)
            retry.complete(Unit)
            composition.dispose()
            recomposer.cancel()
            runner.cancelAndJoin()
        }
    }
}
