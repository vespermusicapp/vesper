package `in`.nishantapps.vesper.sandbox

import `in`.nishantapps.vesper.BuildConfig
import dalvik.system.InMemoryDexClassLoader
import java.nio.ByteBuffer

/** Local first-party app code only. No pack metadata, network response or SDK pin can add trust. */
internal object OriginalComposeHost {
    const val digest = "18b7170c4127a9601b6fb18e13e18ba1542b62ee392c3391e6086358ecfad957"

    // Entry arguments are the version 1 Compose session and update adapters.
    fun open(archive: ByteArray): OriginalScreen {
        check(BuildConfig.DEBUG && catalog[NATIVE_ORIGINAL] == digest && NATIVE_ORIGINAL !in sdkUiPacks)
        val content = verifiedPack(NATIVE_ORIGINAL, archive)
        require(content.assets.isEmpty())
        val loader = InMemoryDexClassLoader(ByteBuffer.wrap(content.dex), javaClass.classLoader)
        val type = loader.loadClass("in.nishantapps.vesper.OriginalEntry")
        check(type.classLoader === loader)
        val entry = type.getDeclaredConstructor().newInstance()
        // Compose's ComposableLambda implements several FunctionN interfaces.
        // Kotlin's arity check picks the first one. Check the exact JVM ABI instead.
        val method = type.getMethod("content")
        check(method.returnType == Function4::class.java)
        @Suppress("UNCHECKED_CAST")
        val screenType = Function4::class.java as Class<OriginalScreen>
        return checkNotNull(screenType.cast(method.invoke(entry)))
    }
}
