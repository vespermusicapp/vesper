package `in`.nishantapps.vesper.ui.settings

import android.content.Context
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.nishantapps.vesper.BuildConfig
import kotlinx.coroutines.*
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

internal class FeedbackPrompt(context: Context) {
    private val prefs = context.getSharedPreferences("feedback_prompt", Context.MODE_PRIVATE)
    private val info = context.packageManager.getPackageInfo(context.packageName, 0)
    fun session() {
        prefs.edit().putInt("sessions", prefs.getInt("sessions", 0) + 1).apply()
    }
    fun eligible(): Boolean {
        val now = System.currentTimeMillis()
        return !prefs.getBoolean("submitted", false) &&
            now >= prefs.getLong("next", 0) &&
            (info.lastUpdateTime > info.firstInstallTime ||
                (now - info.firstInstallTime >= 3 * DAY && prefs.getInt("sessions", 0) >= 5))
    }
    fun defer() { prefs.edit().putLong("next", System.currentTimeMillis() + 7 * DAY).apply() }
    fun submitted() { prefs.edit().putBoolean("submitted", true).apply() }
    companion object { private const val DAY = 86400000L }
}

private suspend fun submitFeedback(values: List<String>): Boolean = withContext(Dispatchers.IO) {
    val ids = listOf("1143241824","25088148","1852857607","871460321","150827462","1544961590","593082770","454661712")
    val body = ids.zip(values).joinToString("&") { (id, value) ->
        "entry.$id=" + URLEncoder.encode(value, "UTF-8")
    }
    val connection = URL("https://docs.google.com/forms/d/e/1FAIpQLScBNd1tdnafXfd7pwjCnfMxewZaJWVhR3UkzFmzwMof9yBylg/formResponse").openConnection() as HttpsURLConnection
    try {
        connection.requestMethod = "POST"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        connection.responseCode in 200..299
    } finally { connection.disconnect() }
}

@Composable
internal fun FeedbackSheet(prompt: FeedbackPrompt, onClose: () -> Unit) {
    var overall by rememberSaveable { mutableIntStateOf(0) }
    var design by rememberSaveable { mutableIntStateOf(0) }
    var playback by rememberSaveable { mutableIntStateOf(0) }
    var bugs by rememberSaveable { mutableStateOf("") }
    var suggestions by rememberSaveable { mutableStateOf("") }
    var extra by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if(success) "Thank you!" else "Help improve Vesper", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        if(success) {
            Text("Your feedback has been submitted.", color = Muted, fontSize = 14.sp)
            GlassActionButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Done", color = Accent) }
        } else {
            RatingRow("Overall experience", overall, !busy) { overall = it }
            RatingRow("UI and design", design, !busy) { design = it }
            RatingRow("Playback experience", playback, !busy) { playback = it }
            GlassTextField(bugs, { if(!busy) bugs = it.take(2000) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Bugs or issues (optional)", color = Muted) }, maxLines = 4)
            GlassTextField(suggestions, { if(!busy) suggestions = it.take(2000) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Feature suggestions (optional)", color = Muted) }, maxLines = 4)
            GlassTextField(extra, { if(!busy) extra = it.take(2000) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Additional feedback (optional)", color = Muted) }, maxLines = 4)
            Text("Your answers, app version and Android version are sent to Google Forms. Please avoid including personal information.", color = Muted, fontSize = 12.sp, lineHeight = 17.sp)
            if(error) Text("Submission could not be confirmed. Please try again.", color = androidx.compose.ui.graphics.Color(0xffffaaa8))
            GlassActionButton(enabled = !busy && overall > 0 && design > 0 && playback > 0, modifier = Modifier.fillMaxWidth(), onClick = {
                busy = true
                error = false
                scope.launch {
                    try {
                        if(submitFeedback(listOf(overall.toString(), design.toString(), playback.toString(), bugs, suggestions, extra, BuildConfig.VERSION_NAME, Build.VERSION.RELEASE))) {
                            prompt.submitted()
                            success = true
                        } else error = true
                    } catch(e: CancellationException) { throw e }
                    catch(e: Exception) { error = true }
                    finally { busy = false }
                }
            }) { Text(if(busy) "Sending…" else "Send feedback", color = Accent) }
            GlassActionButton(onClick = onClose, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Not now", color = Muted) }
        }
    }
}

@Composable
private fun RatingRow(label: String, rating: Int, enabled: Boolean, onRating: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for(i in 1..5) {
                Box(Modifier.weight(1f).height(44.dp).glass(16, if(i <= rating) 1.25f else .55f)
                    .selectable(selected = i == rating, enabled = enabled, role = Role.RadioButton, onClick = { onRating(i) })
                    .semantics { contentDescription = "$label: $i out of 5" },
                    contentAlignment = Alignment.Center) {
                    Text(if(i <= rating) "★" else "☆", color = if(i <= rating) Accent else Muted, fontSize = 24.sp)
                }
            }
        }
    }
}
