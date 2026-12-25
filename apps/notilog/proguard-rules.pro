# Gemini Nano runs in the AICore system app; ML Kit talks to it over Binder. Objects crossing that
# boundary are looked up by class name, so R8 must not rename or strip any of them.
-keep class com.google.mlkit.genai.** { *; }
-keep class com.google.android.apps.aicore.** { *; }
-keep class * implements android.os.IInterface { *; }
-keep class * implements android.os.Parcelable { *; }
-keepnames class * extends android.os.Binder
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.apps.aicore.**

# LiteRT-LM (the "About me" model): native code calls back into these classes by name.
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.gson.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn kotlin.reflect.jvm.internal.**
