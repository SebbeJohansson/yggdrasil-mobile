package io.github.sebbejohansson.yggdrasil

import android.app.ActivityManager
import android.content.Intent
import android.os.BatteryManager
import android.os.Environment
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.sebbejohansson.yggdrasil.boot.BootChoice
import io.github.sebbejohansson.yggdrasil.dellingr.ActionKind
import io.github.sebbejohansson.yggdrasil.gjallar.Severity
import io.github.sebbejohansson.yggdrasil.hermodr.MessageRequest
import io.github.sebbejohansson.yggdrasil.hermodr.Priority
import io.github.sebbejohansson.yggdrasil.history.HistoryEvent
import io.github.sebbejohansson.yggdrasil.history.HistoryKind
import io.github.sebbejohansson.yggdrasil.huginn.PhoneNotification
import io.github.sebbejohansson.yggdrasil.huginn.Sources
import io.github.sebbejohansson.yggdrasil.llm.Privacy
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import java.time.LocalDate

/**
 * Draws each screen on the JVM, about the size of a Pixel 9 Pro XL, into
 * `app/build/screenshots/`. Not a pixel comparison: it's there to look at
 * the screens without a phone, and it fails only if a screen can't draw.
 *
 * One test per screen, so one screen can be drawn on its own:
 * `scripts/preview.sh shots alerts`. Each screen gets the data the screens
 * before it in the app's tour had, so the pictures stay the same.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ScreenshotTest {

    // Before the activity starts: today's boot already seen, and no quick
    // check, except for the boot test itself.
    @get:Rule(order = 0) val skipBoot = TestRule { base, description ->
        object : Statement() {
            override fun evaluate() {
                if (description.methodName != "boot") {
                    val c = ApplicationProvider.getApplicationContext<YggApp>().container
                    c.bootSettings.lastDay = LocalDate.now()
                    c.bootSettings.choice = BootChoice(quick = false)
                }
                base.evaluate()
            }
        }
    }

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private val shots = Shots(compose)
    private val app get() = ApplicationProvider.getApplicationContext<YggApp>()
    private val c get() = app.container

    @Before fun stepClockByHand() {
        compose.mainClock.autoAdvance = false
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        shots.settle(minMs = 500)
    }

    private fun tapIcon(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        shots.settle(minMs = 500)
    }

    // ---- The data, in the order the app's tour adds it ----

    private fun inbox() = runBlocking {
        c.gjallar.raise("vedrfolnir", "battery", Severity.WARNING, "Battery below 15%", "Charging would help.")
        c.gjallar.raise("dellingr", "job-failed", Severity.CRITICAL, "Morning brief job failed", "Norn didn't answer in 60 s.")
        c.gjallar.raise("munin", "heartbeat", Severity.INFO, "Hugging Face slow", "Model download at 2 MB/s.")
        c.gjallar.raise("test", "old", Severity.WARNING, "Storage almost full")
        c.gjallar.resolve("test", "old")
        c.hermodr.send(MessageRequest("norn", "Meeting in 10 minutes", "Design review with the app team.", priority = Priority.HIGH))
        c.hermodr.send(MessageRequest("huginn", "New reply from your manager", "About the release plan.", priority = Priority.NORMAL))
        c.hermodr.send(MessageRequest("dellingr", "Weekly recap is ready", priority = Priority.LOW, push = false))
    }

    // Robolectric's phone has no battery or disk: give it a believable one.
    private fun phone() {
        inbox()
        app.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED)
                .putExtra(BatteryManager.EXTRA_LEVEL, 13).putExtra(BatteryManager.EXTRA_SCALE, 100)
                .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
                .putExtra(BatteryManager.EXTRA_TEMPERATURE, 312),
        )
        ShadowStatFs.registerStats(Environment.getDataDirectory(), 62_500_000, 27_000_000, 27_000_000)
        shadowOf(app.getSystemService(ActivityManager::class.java)).setMemoryInfo(
            ActivityManager.MemoryInfo().apply { totalMem = 16_000_000_000; availMem = 6_400_000_000 },
        )
        runBlocking { c.vedrfolnir.check() }
    }

    private fun jobs() {
        phone()
        runBlocking {
            c.dellingr.create("Morning brief", "every weekday at 8", ActionKind.ASK, "Give me a short, calm start to the day.", push = true)
            c.dellingr.create("Stretch", "every 2 hours", ActionKind.NOTIFY, "Stand up and stretch.", push = false)
            c.dellingr.runNow(c.dellingr.jobs().first { it.name == "Stretch" }.id)
        }
    }

    private fun huginn() {
        jobs()
        runBlocking {
            c.people.names = setOf("Kim Svensson")
            val now = java.time.Instant.now()
            c.huginn.handle(Sources.notification(
                PhoneNotification("a", "com.slack", "Slack", "Kim Svensson", "Got a minute before the review?", null, false, now),
                c.people.names,
            ))
            c.huginn.handle(Sources.notification(
                PhoneNotification("b", "com.microsoft.teams", "Teams", "Ops", "Prod is down, need you ASAP", null, false, now),
                emptySet(),
            ))
        }
    }

    private fun norn() {
        huginn()
        runBlocking {
            c.brain.remember("The user's manager is Ada Lind.")
            c.brain.remember("The user's team ships the app every second Thursday.")
            c.brain.remember("The user takes the 8:12 train to work.")
            c.nornChat.startNew()
            c.nornChat.ask("What should I bring to the release review?", Privacy.ON_DEVICE_ONLY)
            c.nornChat.answered("The release notes, the crash numbers since the last build, and anything Ada asked to see.")
        }
    }

    // A season of history, so the tree has grown and stones are carved.
    private fun history() {
        norn()
        runBlocking {
            val day = 86_400_000L
            val start = System.currentTimeMillis() - 120 * day
            val facts = listOf("Works on the mobile app", "Manager is Ada Lind", "Likes short answers", "Runs on Sundays",
                "Team ships every second Thursday", "Takes the 8:12 train", "Prefers Swedish fika at 3", "Reviews PRs mornings")
            for (i in 0 until 40) {
                c.history.record(HistoryEvent(HistoryKind.BRANCH, "seed:$i", start + (i * 2.9 * day).toLong(), facts[i % facts.size]))
            }
            for (i in 0 until 5) {
                c.history.record(HistoryEvent(HistoryKind.BRANCH, "busy:$i", start + 30 * day + i * 3_600_000L, facts[i]))
            }
            c.history.record(HistoryEvent(HistoryKind.SCAR, "healed:storm", start + 60 * day, "Battery below 15% healed", start + 59 * day))
            c.history.record(HistoryEvent(HistoryKind.SCAR, "healed:disk", start + 90 * day, "Storage almost full healed", start + 90 * day - 3_600_000L))
            for (i in 0 until 4) {
                c.history.record(HistoryEvent(HistoryKind.RAVEN, "raven:$i", start + (45 + i * 18) * day, "Kim Svensson asked for a minute"))
            }
        }
    }

    // Focus on, for the next 50 minutes.
    private fun focus() {
        history()
        runBlocking { c.hermodr.startFocus(java.time.Instant.now().plus(java.time.Duration.ofMinutes(50))) }
    }

    // Two messages held during Focus, then Focus ended: they come as a recap.
    private fun focusEnded() {
        focus()
        runBlocking {
            c.hermodr.send(MessageRequest("huginn", "Kim asked about the release", priority = Priority.NORMAL))
            c.hermodr.send(MessageRequest("dellingr", "Weekly recap is ready", priority = Priority.NORMAL))
            c.hermodr.endFocus()
        }
    }

    // Promises: kept by hand here (the model reads chat and shared text on the phone).
    private fun promises() {
        focusEnded()
        runBlocking {
            val d = LocalDate.now()
            c.promises.add("Send Kim the Q3 deck", "Kim", d.plusDays(1).toString())
            c.promises.add("Check the contract with legal", "Ada", d.plusDays(4).toString())
            c.promises.add("Book the team offsite", "", "")
        }
    }

    // Performance: who pulls on the model, the rounds, the data.
    private fun perf() {
        promises()
        val now = java.time.Instant.now()
        fun step(kind: String, ms: Long, ok: Boolean = true, failure: String? = null, amount: Long = 0) = c.perf.record(
            io.github.sebbejohansson.yggdrasil.core.PerfStep("model", kind, now, ms, ok, failure, "Gemma 4 E2B (on this phone)", amount),
        )
        repeat(14) { step("chat", 3_000L + it * 400, amount = 900) }
        repeat(9) { step("memory", 700L + it * 50) }
        step("memory", 30_000, ok = false, failure = "timeout")
        repeat(5) { step("promises", 1_200) }
        repeat(3) { step("huginn", 5_500) }
        c.perf.bytes("saga", "mimir", 184_000, 2_400)
        c.perf.bytes("updates", "apk", 27_700_000, 41_000)
    }

    // ---- One test per screen ----

    /** First open of the day: the boot sequence waits for a tap, then checks the parts. */
    @Test fun boot() {
        inbox()
        shots.shot("0-boot")
        compose.onNodeWithText("TAP TO INITIALIZE").performClick()
        // Every line in (190 ms each) and the verdict up, before the hold ends.
        compose.mainClock.advanceTimeBy(3_000)
        shots.capture("0-boot-check")
    }

    @Test fun ask() {
        inbox()
        shots.shot("1-ask")
    }

    @Test fun alerts() {
        inbox()
        tap("INBOX")
        shots.shot("2-alerts")
    }

    @Test fun messages() {
        inbox()
        tap("INBOX")
        tap("Messages")
        shots.shot("3-messages")
    }

    @Test fun phoneTab() {
        phone()
        tap("SYSTEM")
        shots.shot("4-phone")
    }

    @Test fun jobsTab() {
        jobs()
        tap("SYSTEM")
        tap("Jobs")
        shots.shot("5-jobs")
    }

    @Test fun huginnTab() {
        huginn()
        tap("SYSTEM")
        tap("Huginn")
        shots.shot("6-huginn")
    }

    @Test fun memory() {
        norn()
        tap("Memory")
        shots.shot("7-memory")
    }

    @Test fun chats() {
        norn()
        tap("Chats")
        shots.shot("8-chats")
    }

    @Test fun chat() {
        norn()
        tap("Chats")
        tap("What should I bring to the release review?")
        shots.shot("9-ask-chat")
    }

    @Test fun settings() {
        norn()
        tap("⚙")
        shots.shot("12-settings")
    }

    @Test fun tree() {
        history()
        tap("SYSTEM")
        tap("Tree")
        shots.shot("10-tree")
    }

    @Test fun runes() {
        history()
        tap("SYSTEM")
        tap("Runes")
        shots.shot("11-runes")
    }

    /** Focus: the strip under the top bar, on the Ask page. */
    @Test fun focusStrip() {
        focus()
        tap("ASK")
        shots.shot("13-focus")
    }

    @Test fun focusRecap() {
        focusEnded()
        tap("INBOX")
        tap("Messages")
        shots.shot("14-focus-recap")
    }

    /** The arc reactor opens Health: every part, its loops and its alerts. */
    @Test fun health() {
        focusEnded()
        tapIcon("Health of the parts")
        shots.shot("15-health")
    }

    @Test fun promisesTab() {
        promises()
        tap("INBOX")
        tap("Promises")
        shots.shot("16-promises")
    }

    @Test fun today() {
        promises()
        tap("ASK")
        shots.shot("17-today")
    }

    /** Performance, behind Health. */
    @Test fun performance() {
        perf()
        tapIcon("Health of the parts")
        tap("Performance")
        shots.shot("18-performance")
    }

    /** Code: "This phone" offers the bridge for cloud sessions with no computer on. */
    @Test fun code() {
        perf()
        tap("CODE")
        shots.shot("19-code")
    }
}
