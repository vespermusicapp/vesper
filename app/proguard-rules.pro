# Keep JavaScript-callable method names and signatures used by the app's
# WebView bridges. Android's manifest entry points and library-specific
# reflection rules are supplied by AGP and dependencies.
-keepclassmembers class in.nishantapps.vesper.** {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve useful source locations in retraced release crash reports.
-keepattributes SourceFile,LineNumberTable
