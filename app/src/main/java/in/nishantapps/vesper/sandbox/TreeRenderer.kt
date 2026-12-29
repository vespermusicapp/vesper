package `in`.nishantapps.vesper.sandbox

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import `in`.nishantapps.vesper.core.model.Record
import `in`.nishantapps.vesper.core.state.RoomModel
import vesper.pack.*
import kotlinx.coroutines.launch
import vesper.sdk.Transport as Command

internal fun Node.font(active: FontFamily?) = when (Face.entries[value]) {
    Face.USER -> active ?: FontFamily.Default
    Face.SERIF -> FontFamily.Serif
    Face.SANS -> FontFamily.SansSerif
    Face.MONO -> FontFamily.Monospace
}

@Composable
internal fun RenderTree(node: Node, style: Layout, leaf: @Composable (Node) -> Unit) {
    val alignment = if (style.centered) Alignment.CenterHorizontally else Alignment.Start
    val wide = Modifier.fillMaxWidth()
    when (node.kind) {
        Kind.COLUMN -> Column(wide, Arrangement.spacedBy(node.value.dp), alignment) {
            node.children.forEach { RenderTree(it, style, leaf) }
        }
        Kind.ROW -> Row(wide, Arrangement.spacedBy(node.value.dp), Alignment.CenterVertically) {
            node.children.forEach { child ->
                Box(Modifier.weight(1f), Alignment.Center) { RenderTree(child, style, leaf) }
            }
        }
        Kind.SPLIT -> BoxWithConstraints(wide) {
            val kind = if (maxWidth >= node.value.dp) Kind.ROW else Kind.COLUMN
            RenderTree(node.copy(kind = kind, value = node.extra), style, leaf)
        }
        Kind.GRADIENT -> {
            val start by animateColorAsState(Color(node.value), tween(style.transitionMs), label = "gradient")
            val end by animateColorAsState(Color(node.extra), tween(style.transitionMs), label = "gradientEnd")
            Box(wide.background(Brush.verticalGradient(listOf(start, end)))) {
                RenderTree(node.children.single(), style, leaf)
            }
        }
        Kind.GLASS -> {
            val shape = RoundedCornerShape(node.value.dp)
            Box(wide.clip(shape).background(Brush.linearGradient(listOf(
                Color.White.copy(.14f), Color.White.copy(.035f))))
                .border(1.dp, Color.White.copy(.19f), shape).padding(node.extra.dp)) {
                RenderTree(node.children.single(), style, leaf)
            }
        }
        Kind.BOX -> Box(wide.padding(node.value.dp), Alignment.Center) {
            RenderTree(node.children.single(), style, leaf)
        }
        else -> leaf(node)
    }
}

internal fun Modifier.coverGestures(mode: Int, m: RoomModel, song: Record?): Modifier {
    if (song == null) return this
    val gesture = Gesture.entries[mode]
    var result = this
    if (gesture == Gesture.SWIPE_TRACK || gesture == Gesture.BOTH) {
        result = result.pointerInput(song.id, mode) {
            var offset = 0f
            val threshold = 64.dp.toPx()
            detectHorizontalDragGestures(
                onDragStart = { offset = 0f },
                onDragEnd = {
                    if (offset < -threshold) m.next()
                    if (offset > threshold) m.previousSong()
                }
            ) { change, dx -> change.consume(); offset += dx }
        }
    }
    if (gesture == Gesture.DOUBLE_LIKE || gesture == Gesture.BOTH) {
        result = result.pointerInput(song.id, mode) {
            detectTapGestures(onDoubleTap = { if (song.id !in m.liked) m.toggleLike(song) })
        }
    }
    return result
}

@Composable
internal fun PackIcon(points: List<Int>, tint: Color) {
    Canvas(Modifier.size(26.dp)) {
        val unit = size.minDimension / 24f
        for (i in 2 until points.size step 2) {
            drawLine(tint, Offset(points[i-2]*unit, points[i-1]*unit),
                Offset(points[i]*unit, points[i+1]*unit), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
internal fun Transport(node: Node, m: RoomModel, enabled: Boolean, style: Layout) {
    val player = LocalPackPlayer.current
    val scope = rememberCoroutineScope()
    fun submit(command: Command) { scope.launch { player.send(command) } }
    if (node.kind == Kind.PLAY) {
        val label = if (m.playing) "Pause" else "Play"
        FilledIconButton({ submit(Command.TOGGLE) }, Modifier.size(node.value.dp).semantics { contentDescription = label },
            enabled = enabled, shape = RoundedCornerShape(style.cornerDp.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(style.accent))) {
            Canvas(Modifier.size(22.dp)) {
                val ink = Color(style.background)
                if (m.playing) {
                    for (x in listOf(.32f,.68f)) drawLine(ink, Offset(size.width*x,0f),
                        Offset(size.width*x,size.height), 5.dp.toPx())
                } else {
                    drawPath(Path().apply {
                        moveTo(size.width*.2f, 0f)
                        lineTo(size.width, center.y)
                        lineTo(size.width*.2f, size.height)
                        close()
                    }, ink)
                }
            }
        }
    } else {
        val prev = node.kind == Kind.PREV
        val label = if (prev) "Previous" else "Next"
        IconButton({ submit(if (prev) Command.PREVIOUS_SONG else Command.NEXT) },
            Modifier.semantics { contentDescription = label }, enabled = enabled) {
            if (node.points.isEmpty()) Text(if (prev) "Prev" else "Next")
            else PackIcon(node.points, LocalContentColor.current)
        }
    }
}
