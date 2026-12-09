# Release builds drop verbose, debug, and info logging entirely (PRD §11: no amounts, titles,
# notification text, or statement text in logs). AppLog is the only caller of android.util.Log.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# PDFBox (pdfbox-android). The optional JPEG 2000 decoder is never used for text extraction.
-dontwarn com.gemalto.jp2.**
# Security handlers and font metrics are found by reflection and resource lookups; password-protected
# bank statements must open in release builds, so keep PDFBox and FontBox whole.
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
