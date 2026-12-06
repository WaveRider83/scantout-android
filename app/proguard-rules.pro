# Scantout v5 — règles release
# ML Kit / Play Services & onnxruntime embarquent des consumer rules ; on garde seulement les points sensibles connus.
-keep class com.google.mlkit.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn ai.onnxruntime.**
# OpenCV : l'AAR officiel (org.opencv:opencv) ne fournit AUCUNE consumer rule. La JNI est
# résolue par nom de classe/méthode (Java_org_opencv_...) : toute obfuscation casserait le
# chargement natif en release (UnsatisfiedLinkError). On garde tout le paquet tel quel.
-keep class org.opencv.** { *; }
-dontwarn org.opencv.**
# FileProvider / serialization implicite
-keep class * extends android.content.ContentProvider { *; }
