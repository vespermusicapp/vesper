package `in`.nishantapps.vesper.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Vesper's own chrome only. The verification provider owns the widget and all interactions in it. */
@Composable
internal fun PlaybackVerificationCard(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    failed: Boolean = false,
    loading: Boolean = false,
    dismissLabel: String? = null,
    onDismiss: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    val accent = if (failed) Color(0xffffaaa8) else Accent
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.fillMaxWidth()
            .shadow(9.dp, shape, clip = false)
            .clip(shape)
            .background(lerp(Night, Accent, .075f))
            .border(1.dp, Ink.copy(alpha = .10f), shape)
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = .14f)),
                contentAlignment = Alignment.Center
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(23.dp), color = accent, strokeWidth = 2.dp)
                } else {
                    Icon(
                        if (failed) RecordIcons.VerificationAlert else RecordIcons.ShieldLock,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = accent
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp)
                if (subtitle != null) Text(subtitle, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (onDismiss != null && dismissLabel != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(RecordIcons.Close, dismissLabel, Modifier.size(20.dp), tint = Muted)
                }
            }
        }
        content()
    }
}
