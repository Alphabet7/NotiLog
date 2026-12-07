# ML Kit GenAI talks to the AICore system service over Binder; keep it intact.
-keep class com.google.mlkit.genai.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
