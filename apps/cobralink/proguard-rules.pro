# Keep kotlinx.serialization models, Companion serializers & annotations
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.AnnotationsKt
-keep,includedescriptorclasses class com.cobralink.app.decoder.** { *; }
-keep,includedescriptorclasses class com.cobralink.app.storage.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    public static *** serializer();
}
