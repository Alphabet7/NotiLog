# Applied to every app that uses :core.
# AGP 9 runs R8 in full mode, which strips constructors that are only called by reflection.
# These libraries create objects that way at startup, so their constructors must be kept.

# Room (used inside WorkManager): databases are instantiated reflectively.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
# WorkManager: workers and input mergers are created by class name.
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger { <init>(); }
# androidx.startup initializers are listed in the manifest and created reflectively.
-keep class * implements androidx.startup.Initializer { <init>(); }

# ML Kit (incl. Gemini Nano / GenAI) discovers its components via manifest meta-data and creates them
# by reflection; without these constructors the GenAI client ends up null (NullPointerException).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.common.internal.** { <init>(...); }
-keep class com.google.mlkit.common.sdkinternal.** { *; }
