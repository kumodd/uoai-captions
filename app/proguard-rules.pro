# Keep compact line-number attributes for Play Console R8 retrace without exposing original source paths
-keepattributes *Annotation*, InnerClasses, SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
-repackageclasses 'o'

# Strip verbose/debug/info logs from release DEX bytecode
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep kotlinx.serialization serializers & Room entities
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.uoai.captions.**$$serializer { *; }
-keepclassmembers class com.uoai.captions.** {
    *** Companion;
}
-keepclasseswithmembers class com.uoai.captions.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.uoai.sdk.** { *; }
