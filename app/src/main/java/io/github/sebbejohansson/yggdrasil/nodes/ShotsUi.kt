package io.github.sebbejohansson.yggdrasil.nodes

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.sebbejohansson.yggdrasil.ui.Hud
import io.github.sebbejohansson.yggdrasil.ui.HudButton
import io.github.sebbejohansson.yggdrasil.ui.HudButtonKind
import io.github.sebbejohansson.yggdrasil.ui.HudFonts
import io.github.sebbejohansson.yggdrasil.ui.HudLabel
import io.github.sebbejohansson.yggdrasil.ui.HudText
import kotlinx.coroutines.launch
import java.io.IOException

/** How tall a picture is drawn in the review's rows; a tap shows it whole. */
private const val THUMB_DP = 180

/**
 * The goal dialog's decoded screenshots, by agent and name, so reopening a
 * review or the full-screen view doesn't fetch and decode them again. Lives
 * as long as the dialog: a fresh open reads the pictures anew.
 */
class ShotCache {
    private val images = HashMap<String, ImageBitmap>()

    @Synchronized fun get(agent: String, name: String): ImageBitmap? = images["$agent/$name"]

    @Synchronized fun put(agent: String, name: String, image: ImageBitmap) { images["$agent/$name"] = image }
}

/** A screenshot's bytes as a picture; call it off the main thread. */
fun decodeShot(bytes: ByteArray): ImageBitmap =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() ?: throw IOException("not a picture")

/** Loads one of a part's screenshots: from the cache, or fetched and decoded off the main thread. */
typealias ShotLoader = suspend (ReviewShot) -> Result<ImageBitmap>

/**
 * The branch's before/after pictures: one row per view, Before and After
 * side by side (a missing side is a dash), a tap opening the pair full screen.
 */
@Composable
fun ShotRowsView(rows: List<ShotRow>, load: ShotLoader) {
    if (rows.isEmpty()) return
    var open by remember(rows) { mutableStateOf<Pair<ShotRow, Boolean>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HudLabel("Screenshots", color = Hud.cyan)
        rows.forEach { row ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(row.view, style = HudText.meta.copy(color = Hud.text, fontFamily = HudFonts.mono), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShotSide("Before", row.before, "no before", load, Modifier.weight(1f)) { open = row to true }
                    ShotSide("After", row.after, "no after", load, Modifier.weight(1f)) { open = row to false }
                }
            }
        }
    }
    open?.let { (row, before) -> ShotViewer(row, before, load, onDismiss = { open = null }) }
}

@Composable
private fun ShotSide(label: String, shot: ReviewShot?, missing: String, load: ShotLoader, modifier: Modifier, onOpen: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        HudLabel(label, color = if (shot == null) Hud.overlay0 else Hud.overlay2)
        Box(
            Modifier.fillMaxWidth().height(THUMB_DP.dp).background(Hud.mantle)
                .then(if (shot != null) Modifier.clickable(onClick = onOpen) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (shot == null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("—", style = HudText.title.copy(color = Hud.overlay0))
                Text(missing, style = HudText.meta.copy(color = Hud.overlay0))
            } else ShotPicture(shot, load, ContentScale.Fit, Modifier.fillMaxSize())
        }
    }
}

/** One picture, loading it the first time it is drawn. */
@Composable
private fun ShotPicture(shot: ReviewShot, load: ShotLoader, scale: ContentScale, modifier: Modifier) {
    var image by remember(shot) { mutableStateOf<ImageBitmap?>(null) }
    var error by remember(shot) { mutableStateOf<String?>(null) }
    LaunchedEffect(shot) {
        load(shot).onSuccess { image = it }.onFailure { error = it.message ?: "could not load it" }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val picture = image
        when {
            picture != null -> Image(picture, contentDescription = shot.name, modifier = Modifier.fillMaxSize(), contentScale = scale)
            error != null -> Text(error!!, style = HudText.meta.copy(color = Hud.amber), modifier = Modifier.padding(6.dp), maxLines = 4, overflow = TextOverflow.Ellipsis)
            else -> Text("Loading…", style = HudText.meta)
        }
    }
}

/**
 * A view's pair full screen: Before and After as buttons to switch, or a
 * swipe between them; only the sides that exist are pages.
 */
@Composable
private fun ShotViewer(row: ShotRow, startBefore: Boolean, load: ShotLoader, onDismiss: () -> Unit) {
    val pages = listOfNotNull(row.before?.let { "Before" to it }, row.after?.let { "After" to it })
    if (pages.isEmpty()) return
    val start = pages.indexOfFirst { (_, s) -> s.before == startBefore }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = start) { pages.size }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Hud.crust).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(row.view, style = HudText.small.copy(color = Hud.text, fontFamily = HudFonts.mono), modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                HudButton("Close", onDismiss, kind = HudButtonKind.SMALL)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pages.forEachIndexed { i, (label, _) ->
                    HudButton(label, { scope.launch { pager.animateScrollToPage(i) } },
                        kind = if (pager.currentPage == i) HudButtonKind.SELECTED else HudButtonKind.SMALL)
                }
                if (row.before == null) Text("no before", style = HudText.meta.copy(color = Hud.overlay0))
                if (row.after == null) Text("no after", style = HudText.meta.copy(color = Hud.overlay0))
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
                ShotPicture(pages[page].second, load, ContentScale.Fit, Modifier.fillMaxSize().background(Hud.mantle))
            }
        }
    }
}
