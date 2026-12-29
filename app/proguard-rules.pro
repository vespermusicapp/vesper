# Keep JavaScript-callable method names and signatures used by the app's
# WebView bridges. Android's manifest entry points and library-specific
# reflection rules are supplied by AGP and dependencies.
-keepclassmembers class in.nishantapps.vesper.** {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve useful source locations in retraced release crash reports.
-keepattributes SourceFile,LineNumberTable

# Downloaded packs link to this ABI by its original JVM class and method names.
-keep class vesper.pack.** { *; }
-keep interface vesper.pack.** { *; }
-keep class kotlin.jvm.internal.Intrinsics { *; }
-keep class kotlin.collections.CollectionsKt** { *; }
-keep class kotlin.jvm.functions.Function1 { *; }
-keep class kotlin.Unit { *; }
