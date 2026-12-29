# The helper is started by name, from a command line.
-keep class com.jubayed.baithak.ear.Ear { public static void main(java.lang.String[]); }
# The speech engine's native half reads these classes' fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
# So does the native half of ONNX Runtime.
-keep class ai.onnxruntime.** { *; }
-dontwarn org.conscrypt.**
-dontwarn com.android.org.conscrypt.**
-dontwarn org.apache.harmony.xnet.provider.jsse.**
-keepattributes SourceFile,LineNumberTable
