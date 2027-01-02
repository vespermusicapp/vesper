package `in`.nishantapps.vesper.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

// Only the trusted native entry provides overrides, scoped to its composition.
// SDK documents never supply executable controls to the host.
internal class HostControls(
    val panel: (Modifier, Int, Float) -> Modifier,
    val action: @Composable (() -> Unit, Modifier, Boolean, @Composable RowScope.() -> Unit) -> Unit,
    val choice: @Composable (Boolean, () -> Unit, @Composable () -> Unit, Modifier, (@Composable () -> Unit)?) -> Unit,
    val toggle: @Composable (Boolean, (Boolean) -> Unit, Modifier) -> Unit,
    val search: @Composable (String, (String) -> Unit, Modifier, Boolean, (@Composable () -> Unit)?, (@Composable () -> Unit)?) -> Unit,
    val slider: @Composable (Float, (Float) -> Unit, () -> Unit, Boolean, Modifier, Boolean, String) -> Unit
)

internal val LocalHostControls = staticCompositionLocalOf<HostControls?> { null }

internal fun Modifier.hostPanel(radius: Int, strength: Float = 1f) = composed {
    val shape = RoundedCornerShape(radius.dp)
    LocalHostControls.current?.panel?.invoke(this, radius, strength)
        ?: clip(shape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .8f))
}

@Composable
internal fun HostButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                        content: @Composable RowScope.() -> Unit) {
    val controls = LocalHostControls.current
    if (controls != null) controls.action(onClick, modifier, enabled, content)
    else FilledTonalButton(onClick, modifier, enabled = enabled, content = content)
}

@Composable
internal fun HostChoice(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
                        modifier: Modifier = Modifier, leadingIcon: (@Composable () -> Unit)? = null) {
    val controls = LocalHostControls.current
    if (controls != null) controls.choice(selected, onClick, label, modifier, leadingIcon)
    else FilterChip(selected, onClick, label, modifier, leadingIcon = leadingIcon)
}

@Composable
internal fun HostSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val controls = LocalHostControls.current
    if (controls != null) controls.toggle(checked, onCheckedChange, modifier)
    else Switch(checked, onCheckedChange, modifier)
}

@Composable
internal fun HostSearch(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
                        singleLine: Boolean = true, placeholder: (@Composable () -> Unit)? = null,
                        leadingIcon: (@Composable () -> Unit)? = null) {
    val controls = LocalHostControls.current
    if (controls != null) controls.search(value, onValueChange, modifier, singleLine, placeholder, leadingIcon)
    else OutlinedTextField(value, onValueChange, modifier, singleLine = singleLine,
        placeholder = placeholder, leadingIcon = leadingIcon)
}

@Composable
internal fun HostSlider(value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit = {},
                        enabled: Boolean = true, modifier: Modifier = Modifier, compact: Boolean = false,
                        description: String) {
    val controls = LocalHostControls.current
    if (controls != null) controls.slider(value, onValueChange, onValueChangeFinished, enabled, modifier, compact, description)
    else Slider(value, rememberHapticSliderChange(value, onValueChange = onValueChange),
        modifier.semantics { contentDescription = description }, enabled = enabled, onValueChangeFinished = onValueChangeFinished)
}
