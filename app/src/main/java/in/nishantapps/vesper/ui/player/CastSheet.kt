package `in`.nishantapps.vesper.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.playback.CastOutputController
import `in`.nishantapps.vesper.playback.CastRouteItem
import `in`.nishantapps.vesper.ui.components.*

/**
 * Liquid Glass themed Cast & audio output sheet matching Vesper's design language.
 */
@Composable
internal fun CastSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val controller = remember(context) { CastOutputController(context.applicationContext) }
    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.stop() }
    }
    val routes by controller.routes.collectAsState()
    val active by controller.activeRoute.collectAsState()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .glass(14, if (active != null) 1.3f else 0.9f),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (active != null) RecordIcons.CastConnected else RecordIcons.Cast,
                    contentDescription = null,
                    tint = if (active != null) Accent else Ink,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (active != null) "Casting to ${active!!.name}" else "Cast to a device",
                    color = Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (active != null) "Tap another device or disconnect below" else "Choose a nearby speaker, TV, or Cast output",
                    color = Muted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(modifier = Modifier.fillMaxWidth().glass(24, 1.15f)) {
            if (routes.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Searching for Cast and audio output devices…",
                        color = Muted,
                        fontSize = 14.sp
                    )
                }
            } else {
                routes.forEachIndexed { index, item ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 58.dp, end = 16.dp)
                                .height(1.dp)
                                .background(Ink.copy(alpha = 0.085f))
                        )
                    }
                    CastRouteRow(
                        item = item,
                        onClick = {
                            controller.selectRoute(item)
                            if (!item.isDefault) onDismiss()
                        }
                    )
                }
            }
        }

        val currentVolumeTarget = active ?: routes.firstOrNull { it.isSelected }
        if (currentVolumeTarget != null && currentVolumeTarget.maxVolume > 0) {
            Column(
                modifier = Modifier.fillMaxWidth().glass(20, 0.9f).padding(horizontal = 15.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Output volume", color = Muted, fontSize = 12.sp)
                    Text(
                        "${((currentVolumeTarget.volume.toFloat() / currentVolumeTarget.maxVolume) * 100).toInt()}%",
                        color = Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                GlassSlider(
                    value = (currentVolumeTarget.volume.toFloat() / currentVolumeTarget.maxVolume).coerceIn(0f, 1f),
                    onValueChange = { controller.setVolume(currentVolumeTarget, it) },
                    description = "Cast output volume"
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassActionButton(
                onClick = {
                    controller.openSystemCastSettings()
                    onDismiss()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(RecordIcons.Cast, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("System Cast", maxLines = 1)
            }
            if (active != null) {
                GlassActionButton(
                    onClick = {
                        controller.disconnectToPhone()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Disconnect", color = Accent, maxLines = 1)
                }
            }
        }

        Text(
            text = "Uses Android's built-in Cast & audio output router for instant device switching. Direct Google Cast receiver playback requires the optional Play Services Cast SDK.",
            color = Muted,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun CastRouteRow(item: CastRouteItem, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glow by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "cast row press"
    )
    val tint by animateColorAsState(
        targetValue = if (item.isSelected) Accent else Ink,
        animationSpec = tween(220),
        label = "cast row tint"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Accent.copy(alpha = if (item.isSelected) 0.12f else 0.08f * glow),
                        Ink.copy(alpha = 0.06f * glow)
                    )
                )
            )
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when {
                item.isSelected && item.isRemoteOrBluetooth -> RecordIcons.CastConnected
                item.isRemoteOrBluetooth -> RecordIcons.Cast
                else -> RecordIcons.Equalizer
            },
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp).graphicsLayer {
                scaleX = 1f - 0.07f * glow
                scaleY = 1f - 0.07f * glow
            }
        )
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 13.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.name,
                color = tint,
                fontSize = 15.sp,
                fontWeight = if (item.isSelected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.description,
                color = Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (item.isSelected) {
            Icon(
                imageVector = RecordIcons.Done,
                contentDescription = "Active output",
                tint = Accent,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Icon(
                imageVector = RecordIcons.Chevron,
                contentDescription = null,
                tint = Ink.copy(alpha = 0.45f + 0.35f * glow),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
