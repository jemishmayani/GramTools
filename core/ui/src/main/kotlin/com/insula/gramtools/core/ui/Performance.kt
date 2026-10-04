package com.insula.gramtools.core.ui

import android.view.Choreographer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/**
 * Counts frames while on screen. A frame is "slow" when it took more than 1.5× the display's
 * refresh interval, i.e. at least one frame was missed. Long pauses (app in background) are ignored.
 */
@Composable
fun FrameMonitor(onSessionEnd: (frames: Int, slowFrames: Int) -> Unit) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        val refreshMs = 1000.0 / (view.display?.refreshRate?.takeIf { it > 0f } ?: 60f)
        val choreographer = Choreographer.getInstance()
        var last = 0L
        var frames = 0
        var slow = 0
        var running = true
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (!running) return
                if (last != 0L) {
                    val ms = (frameTimeNanos - last) / 1_000_000.0
                    if (ms < 500) {
                        frames++
                        if (ms > refreshMs * 1.5) slow++
                    }
                }
                last = frameTimeNanos
                choreographer.postFrameCallback(this)
            }
        }
        choreographer.postFrameCallback(callback)
        onDispose {
            running = false
            choreographer.removeFrameCallback(callback)
            onSessionEnd(frames, slow)
        }
    }
}
