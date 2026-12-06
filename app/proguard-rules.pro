# Scantout v5 — règles release
# ML Kit / Play Services & onnxruntime embarquent des consumer rules ; on garde seulement les points sensibles connus.
-keep class com.google.mlkit.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn ai.onnxruntime.**
# FileProvider / serialization implicite
-keep class * extends android.content.ContentProvider { *; }
