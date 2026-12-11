package com.aether.hifi.feature.onboarding

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aether.hifi.core.common.Provenance
import com.aether.hifi.core.designsystem.AetherButton
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.BulletList
import com.aether.hifi.core.designsystem.ProvenanceBadge
import kotlinx.coroutines.launch

private enum class PageKind { Path, Certainty, Permissions }

private data class OnboardingPage(val kind: PageKind, val title: String, val body: String)

private val pages = listOf(
    OnboardingPage(
        PageKind.Path,
        "Follow the signal.",
        "AETHER shows the path your music takes, from the file or stream to your headphones, and tells you what it can and can't confirm.",
    ),
    OnboardingPage(
        PageKind.Certainty,
        "Three kinds of answers.",
        "Every technical value in AETHER comes with where it came from.",
    ),
    OnboardingPage(
        PageKind.Permissions,
        "Asked only when needed.",
        "AETHER requests nothing at install. Access is requested at the moment a feature needs it.",
    ),
)

@Composable
fun OnboardingRoute(onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == pages.lastIndex

    Column(
        modifier
            .fillMaxSize()
            .background(AetherColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (!isLast) {
                TextButton(onClick = onFinished) {
                    Text("Skip", color = AetherColors.Silver, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { index ->
            PageContent(pages[index], active = pagerState.currentPage == index)
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.Start),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            pages.indices.forEach { i ->
                val width = animateDpAsState(if (i == pagerState.currentPage) 24.dp else 8.dp, label = "dot").value
                Box(
                    Modifier
                        .size(width = width, height = 3.dp)
                        .background(if (i == pagerState.currentPage) AetherColors.Champagne else AetherColors.Hairline),
                )
            }
        }

        AetherButton(
            text = if (isLast) "Enter AETHER" else "Continue",
            onClick = {
                if (isLast) onFinished()
                else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PageContent(page: OnboardingPage, active: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Text(page.title, style = MaterialTheme.typography.headlineLarge, color = AetherColors.Platinum)
        Text(page.body, style = MaterialTheme.typography.bodyLarge, color = AetherColors.Silver)
        when (page.kind) {
            PageKind.Path -> SignalPathIllustration(active)
            PageKind.Certainty -> CertaintyLegend()
            PageKind.Permissions -> BulletList(
                listOf(
                    "Music files: asked when you add a folder.",
                    "USB devices: asked when you plug in a DAC.",
                    "TIDAL account: sign-in happens on TIDAL's own page. AETHER never sees your password.",
                ),
            )
        }
    }
}

/** A concept drawing of the chain, not live data. It draws itself once when the page opens. */
@Composable
private fun SignalPathIllustration(active: Boolean) {
    val labels = remember { listOf("Source", "Decoder", "DSP", "Output", "DAC") }
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            if (reduceMotion) progress.snapTo(1f)
            else {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(1600, easing = FastOutSlowInEasing))
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(32.dp)) {
            val y = size.height / 2
            val xs = List(labels.size) { size.width * (it + 0.5f) / labels.size }
            val reach = xs.first() + (xs.last() - xs.first()) * progress.value
            drawLine(AetherColors.Hairline, Offset(xs.first(), y), Offset(xs.last(), y), 1.dp.toPx())
            drawLine(AetherColors.Champagne, Offset(xs.first(), y), Offset(reach, y), 1.5.dp.toPx())
            xs.forEach { x ->
                val lit = reach >= x - 0.5f
                drawCircle(
                    color = if (lit) AetherColors.Champagne else AetherColors.Hairline,
                    radius = if (lit) 5.dp.toPx() else 4.dp.toPx(),
                    center = Offset(x, y),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEach {
                Text(
                    it,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = AetherColors.Silver,
                )
            }
        }
    }
}

@Composable
private fun CertaintyLegend() {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        LegendRow(Provenance.Verified, "Checked by AETHER against the audio path itself.")
        LegendRow(Provenance.Reported, "Read from Android or your device. As accurate as the device is honest.")
        LegendRow(Provenance.NotAvailable, "The device didn't provide it, so AETHER leaves it blank instead of guessing.")
    }
}

@Composable
private fun LegendRow(provenance: Provenance, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ProvenanceBadge(provenance)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
    }
}
