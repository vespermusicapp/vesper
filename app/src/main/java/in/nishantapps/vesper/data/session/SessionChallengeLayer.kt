package `in`.nishantapps.vesper.data.session

import `in`.nishantapps.vesper.R
import `in`.nishantapps.vesper.ui.components.Accent
import `in`.nishantapps.vesper.ui.components.GlassActionButton
import `in`.nishantapps.vesper.ui.components.PlaybackVerificationCard
import `in`.nishantapps.vesper.ui.components.RecordIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Visible foreground verification with an explicit retry or dismiss action. */
@Composable
fun SessionChallengeLayer(modifier: Modifier = Modifier) {
    val stage by VesperSession.stage.collectAsState()
    val preview by VesperSession.preview.collectAsState()
    if (stage == VesperSession.Stage.Idle) return
    val verifying = stage == VesperSession.Stage.Running || stage == VesperSession.Stage.Interactive
    val failed = stage == VesperSession.Stage.Failed
    val exchanging = stage == VesperSession.Stage.Exchanging
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        BoxWithConstraints(
            Modifier.navigationBarsPadding().padding(vertical = 8.dp).widthIn(max = 380.dp).fillMaxWidth()
        ) {
            val gutter = ((maxWidth - 324.dp) / 2).coerceIn(0.dp, 12.dp)
            PlaybackVerificationCard(
                title = stringResource(when {
                    failed -> R.string.ui_session_verification_failed
                    exchanging -> R.string.ui_creating_session
                    preview -> R.string.ui_verification_preview
                    else -> R.string.ui_quick_check_before_playback
                }),
                subtitle = when {
                    failed -> stringResource(R.string.ui_the_verification_page_or_session_server_did_not_complete_retry)
                    verifying && preview -> stringResource(R.string.ui_demo_only_no_verification_request_or_session)
                    verifying -> stringResource(R.string.ui_complete_security_check)
                    else -> null
                },
                modifier = Modifier.padding(horizontal = gutter),
                failed = failed,
                loading = exchanging,
                dismissLabel = stringResource(if (failed) R.string.ui_dismiss else R.string.ui_cancel),
                onDismiss = {
                    if (failed) VesperSession.dismissFailure() else VesperSession.cancelChallenge()
                }
            ) {
                if (verifying) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (preview) {
                            Row(Modifier.widthIn(max = 300.dp).fillMaxWidth().height(65.dp)
                                .clip(RoundedCornerShape(4.dp)).background(Color(0xFFF4F4F4)).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.ui_local_ui_preview), Modifier.weight(1f), color = Color.Black)
                                TextButton(onClick = { VesperSession.completePreview() }) {
                                    Text(stringResource(R.string.ui_complete_demo), color = Color(0xFF174EA6))
                                }
                            }
                        } else {
                            SessionChallengeHost(Modifier.widthIn(max = 300.dp).fillMaxWidth().height(65.dp))
                        }
                    }
                }
                if (failed) {
                    GlassActionButton(
                        onClick = { VesperSession.warm(force = true) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                    ) {
                        Icon(RecordIcons.Sync, null, Modifier.size(18.dp), tint = Accent)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_retry))
                    }
                }
            }
        }
    }
}
