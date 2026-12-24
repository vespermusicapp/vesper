package `in`.nishantapps.vesper.extensions

import `in`.nishantapps.vesper.core.model.FeatureFlags
import android.annotation.SuppressLint
import android.content.Context
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import androidx.javascriptengine.JavaScriptIsolate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * Experimental v2 engine. Each active screen session has its own isolated process, and
 * only strings cross the boundary. No host objects, accounts, networking,
 * filesystem, playback commands or Android APIs are exposed.
 *
 * The host validates all messages before invoking any native API.
 */
internal object ExtensionRuntime {
    const val MAX_SCRIPT_BYTES = 512 * 1024
    const val MAX_RESULT_BYTES = 64 * 1024
    private const val MAX_HEAP_BYTES = 32L * 1024 * 1024
    private const val CONNECTION_TIMEOUT_SECONDS = 10L
    private const val EVALUATION_TIMEOUT_SECONDS = 2L
    private val mutex = Mutex()

    fun isSupported(): Boolean = FeatureFlags.EXTENSIONS && JavaScriptSandbox.isSupported()

    internal class Session(private val isolate: JavaScriptIsolate) {
        suspend fun evaluate(script: String): String {
            require(script.length <= MAX_SCRIPT_BYTES && script.isNotBlank() &&
                script.toByteArray(Charsets.UTF_8).size <= MAX_SCRIPT_BYTES) {
                "Invalid or oversized extension script."
            }
            return runInterruptible(Dispatchers.IO) {
                val result = isolate.evaluateJavaScriptAsync(script)
                    .get(EVALUATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                check(result.toByteArray(Charsets.UTF_8).size <= MAX_RESULT_BYTES)
                result
            }
        }
    }

    // One active screen session at a time. Its state survives renders and events.
    @SuppressLint("RequiresFeature")
    suspend fun <T> withSession(context: Context, block: suspend Session.() -> T): T =
        mutex.withLock {
            requireExtensionsEnabled()
            check(isSupported()) { "Isolated JavaScript unavailable." }
            val connection = JavaScriptSandbox.createConnectedInstanceAsync(context.applicationContext)
            // Ensure cancellation during connection cannot leak a late sandbox.
            var claimed: JavaScriptSandbox? = null
            try {
                runInterruptible(Dispatchers.IO) {
                    claimed = connection.get(CONNECTION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                }
                val sandbox = checkNotNull(claimed)
                val isolate = withContext(Dispatchers.IO) {
                    for (feature in listOf(
                        JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE,
                        JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT,
                        JavaScriptSandbox.JS_FEATURE_ISOLATE_TERMINATION
                    )) check(sandbox.isFeatureSupported(feature)) { "Required sandbox feature unavailable." }
                    sandbox.createIsolate(IsolateStartupParameters().apply {
                        setMaxHeapSizeBytes(MAX_HEAP_BYTES)
                        setMaxEvaluationReturnSizeBytes(MAX_RESULT_BYTES)
                    })
                }
                Session(isolate).block()
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    if (claimed != null) claimed?.close()
                    else connection.addListener({
                        runCatching { connection.get().close() }
                    }, Executor { it.run() })
                }
            }
        }

    suspend fun evaluate(context: Context, script: String): String {
        require(script.length <= MAX_SCRIPT_BYTES && script.isNotBlank() &&
            script.toByteArray(Charsets.UTF_8).size <= MAX_SCRIPT_BYTES)
        return withSession(context) { evaluate(script) }
    }

    /** Fixed smoke test; no user-provided code is executed by the UI. */
    suspend fun smokeTest(context: Context): Boolean =
        evaluate(context, """
            JSON.stringify({
                value: [1, 2, 3].map(n => n * n).reduce((a, b) => a + b, 0),
                dom: typeof document,
                browser: typeof window,
                android: typeof Android
            })
        """.trimIndent()) ==
            """{"value":14,"dom":"undefined","browser":"undefined","android":"undefined"}"""
}
