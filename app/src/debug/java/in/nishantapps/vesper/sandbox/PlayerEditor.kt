package `in`.nishantapps.vesper.sandbox

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import vesper.pack.Layout
import vesper.pack.Kind
import vesper.pack.Node

internal data class PlayerOptions(
    val rows: List<String>,
    val centered: Boolean,
    val size: Int,
    val spin: Boolean,
    val hidden: Set<String>,
    val accent: Int?
) {
    fun applyTo(base: Layout) = base.copy(
        player = base.reorderIfNeeded(rows),
        rows = rows.filterNot { it in hidden },
        centered = centered,
        titleSp = size,
        rotationMs = if (spin) base.rotationMs.takeIf { it > 0 } ?: 18000 else 0,
        accent = accent ?: base.accent
    )
}

private val optional = setOf("artist", "timeline", "actions")
private val colors = listOf(0xFFFF855F.toInt(), 0xFF39B994.toInt(), 0xFF8571F5.toInt())

@Composable
internal fun EditablePlayer(snapshot: NowPlaying, queue: () -> Unit, content: @Composable (Layout) -> Unit) {
    val context = LocalContext.current
    val base = snapshot.style
    val prefs = remember(snapshot.name) {
        context.getSharedPreferences("player-v2-" + snapshot.name, Context.MODE_PRIVATE)
    }
    var options by remember(prefs) {
        val saved = prefs.getString("rows", null)?.split(",").orEmpty()
        val valid = saved.size == base.rows.size &&
            saved.map { if (it == "vinyl") "artwork" else it }.toSet() ==
            base.rows.map { if (it == "vinyl") "artwork" else it }.toSet()
        mutableStateOf(if (!valid) null else PlayerOptions(saved, prefs.getBoolean("center", base.centered),
            prefs.getInt("size", base.titleSp).coerceIn(18, 48), prefs.getBoolean("spin", false),
            prefs.getStringSet("hidden", emptySet()).orEmpty().intersect(optional),
            prefs.getInt("accent", 0).takeIf { it in colors }))
    }
    var editing by rememberSaveable(snapshot.name) { mutableStateOf(false) }
    val defaults = PlayerOptions(base.rows, base.centered, base.titleSp, base.rotationMs > 0, emptySet(), null)
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content(options?.applyTo(base) ?: base) }
        Row(Modifier.align(Alignment.CenterHorizontally)) {
            TextButton({ editing = true }) { Text("Customize player") }
            TextButton(queue) { Text("Queue") }
        }
    }
    if (!editing) return
    var draft by remember { mutableStateOf(options ?: defaults) }
    AlertDialog(onDismissRequest = { editing = false },
        title = { Text(snapshot.name + " player") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Title size · " + draft.size)
                Slider(draft.size.toFloat(), { draft = draft.copy(size = it.toInt()) }, valueRange = 18f..48f)
                TextButton({ draft = draft.copy(centered = !draft.centered) }) {
                    Text(if (draft.centered) "Alignment · Center" else "Alignment · Left")
                }
                TextButton({
                    draft = draft.copy(rows = draft.rows.map {
                        when (it) { "vinyl" -> "artwork"; "artwork" -> "vinyl"; else -> it }
                    })
                }) { Text(if ("vinyl" in draft.rows) "Cover · Vinyl" else "Cover · Square") }
                TextButton({ draft = draft.copy(spin = !draft.spin) }) {
                    Text(if (draft.spin) "Rotation · On" else "Rotation · Off")
                }
                TextButton({
                    val index = colors.indexOf(draft.accent)
                    draft = draft.copy(accent = colors.getOrNull(index + 1))
                }) { Text("Accent · " + listOf("Theme", "Coral", "Jade", "Iris")[colors.indexOf(draft.accent) + 1]) }
                draft.rows.forEachIndexed { index, row ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.replaceFirstChar { it.uppercase() }, Modifier.weight(1f))
                        if (row in optional) Checkbox(row !in draft.hidden, { shown ->
                            draft = draft.copy(hidden = if (shown) draft.hidden - row else draft.hidden + row)
                        })
                        TextButton({
                            draft = draft.copy(rows = draft.rows.toMutableList().apply {
                                add(index - 1, removeAt(index))
                            })
                        }, enabled = index > 0) { Text("Up") }
                    }
                }
                TextButton({ draft = defaults }) { Text("Restore pack defaults") }
            }
        },
        confirmButton = {
            TextButton({
                options = draft.takeUnless { it == defaults }
                val editor = prefs.edit().clear()
                options?.let {
                    editor.putString("rows", it.rows.joinToString(",")).putBoolean("center", it.centered)
                        .putInt("size", it.size).putBoolean("spin", it.spin)
                        .putStringSet("hidden", it.hidden).putInt("accent", it.accent ?: 0)
                }
                editor.apply()
                editing = false
            }) { Text("Save") }
        },
        dismissButton = { TextButton({ editing = false }) { Text("Cancel") } })
}

// Preserve the authored hierarchy unless the user explicitly rearranged rows.
private fun Layout.reorderIfNeeded(order: List<String>): Node {
    fun List<String>.normalized() = map { if (it == "vinyl") "artwork" else it }
    if (rows.normalized() == order.normalized()) return player
    fun Node.leaves(): List<Node> = if (children.isEmpty()) listOf(this) else children.flatMap { it.leaves() }
    val nodes = player.leaves().associateBy { it.kind }
    val transport = Node(Kind.ROW, 8, children = listOf(Kind.PREV, Kind.PLAY, Kind.NEXT).map(nodes::getValue))
    val entries = order.normalized().map { key ->
        when (key) {
            "artwork" -> nodes.getValue(Kind.ART)
            "transport" -> transport
            else -> nodes.getValue(Kind.valueOf(key.uppercase()))
        }
    }
    val column = Node(Kind.COLUMN, 8, children = entries)
    return Node(Kind.BOX, 16, children = listOf(column))
}
