# Release builds drop verbose, debug, and info logging entirely (PRD §11: no amounts, titles,
# notification text, or statement text in logs). AppLog is the only caller of android.util.Log.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
