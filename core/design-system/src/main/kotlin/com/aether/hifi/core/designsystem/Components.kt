package com.aether.hifi.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The brand motif: a hairline with one champagne node, used under every screen title. */
@Composable
fun SignalRule(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val y = size.height / 2
        val node = 28.dp.toPx()
        drawLine(AetherColors.Hairline, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        drawLine(AetherColors.Champagne, Offset(0f, y), Offset(node, y), 1.5.dp.toPx())
        drawCircle(AetherColors.Champagne, 2.5.dp.toPx(), Offset(node, y))
    }
}

@Composable
fun IconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = AetherColors.Silver,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(48.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else AetherColors.Hairline,
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Title row, optional subtitle and the signal rule. Used by scrolling and list screens alike. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleStyle: TextStyle = MaterialTheme.typography.headlineMedium,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconAction(AetherIcons.Back, "Back", onBack)
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            actions()
        }
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
        }
        Spacer(Modifier.height(12.dp))
        SignalRule()
    }
}

/** Standard scrolling screen: header, then spaced content. */
@Composable
fun AetherScreen(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleStyle: TextStyle = MaterialTheme.typography.headlineMedium,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        ScreenHeader(title = title, subtitle = subtitle, titleStyle = titleStyle, onBack = onBack, actions = actions)
        Spacer(Modifier.height(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun AetherPanel(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(AetherColors.Graphite)
            .border(1.dp, AetherColors.Hairline, shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (caption != null) {
                    Text(caption, style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
                }
            }
            trailing?.invoke()
        }
        content()
    }
}

/** Label/value row for measured data. A null value is always shown as "Not available", never guessed. */
@Composable
fun DataRow(label: String, value: String?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = AetherColors.Titanium,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Text(
            value ?: "Not available",
            style = AetherText.Data,
            color = if (value == null) AetherColors.Titanium else AetherColors.Platinum,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.2f),
        )
    }
}

@Composable
fun BulletList(items: List<String>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { item ->
            Row {
                Box(
                    Modifier
                        .padding(top = 11.dp, end = 12.dp)
                        .size(width = 8.dp, height = 1.dp)
                        .background(AetherColors.Champagne),
                )
                Text(item, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
            }
        }
    }
}

@Composable
fun AetherButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true) {
    val shape = MaterialTheme.shapes.medium
    if (primary) {
        Button(
            onClick = onClick,
            modifier = modifier.heightIn(min = 52.dp),
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = AetherColors.Champagne,
                contentColor = AetherColors.Obsidian,
            ),
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 52.dp),
            shape = shape,
            border = BorderStroke(1.dp, AetherColors.Titanium),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = AetherColors.Platinum),
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }
}
