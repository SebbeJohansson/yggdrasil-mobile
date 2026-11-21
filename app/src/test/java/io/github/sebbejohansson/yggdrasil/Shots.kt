package io.github.sebbejohansson.yggdrasil

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * Draws screens into `app/build/screenshots/` for the screenshot tests.
 * Needs `mainClock.autoAdvance = false`: the backdrop and the reactor
 * animate for ever, so the clock is stepped by hand.
 */
class Shots(private val compose: ComposeTestRule) {
    private val out = File("build/screenshots").also { it.mkdirs() }

    /**
     * Lets taps, animations and the screens' reads on Dispatchers.IO land:
     * steps the clock until the screen's content has stopped changing,
     * instead of sleeping a fixed time. [minMs] of clock always passes, so
     * enter animations and the quick boot check finish.
     */
    fun settle(minMs: Long = 1_500, maxMs: Long = 10_000) {
        val step = 250L
        var passed = 0L
        var last = ""
        var stable = 0
        while (passed < maxMs) {
            Thread.sleep(5) // give IO threads a moment to deliver
            shadowOf(Looper.getMainLooper()).idle()
            compose.mainClock.advanceTimeBy(step)
            passed += step
            val now = compose.onRoot(useUnmergedTree = true).printToString(Int.MAX_VALUE)
            // Work that changes only pixels (app icons, a tree drawn on a
            // canvas) doesn't show in the tree: also wait out busy IO.
            stable = if (now == last && !backgroundBusy()) stable + 1 else 0
            last = now
            if (passed >= minMs && stable >= 3) return
        }
    }

    /** A coroutine worker (Dispatchers.IO / Default) is running, not parked. */
    private fun backgroundBusy() = Thread.getAllStackTraces().keys.any {
        it.name.startsWith("DefaultDispatcher-worker") && it.state == Thread.State.RUNNABLE
    }

    fun capture(name: String) {
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun shot(name: String) {
        settle()
        capture(name)
    }
}
