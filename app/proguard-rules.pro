# Room 生成的实现类通过反射实例化，保留其名称
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomOpenHelper$Delegate { *; }

# OkHttp / Okio 混淆规则
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# MediaSession / NotificationCompat
-keep class android.support.v4.media.** { *; }
-keep class androidx.media.** { *; }

# Jsoup
-dontwarn org.jsoup.**

# Sherpa-ONNX JNI 原生桥接类与方法防混淆
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**
-dontwarn org.apache.commons.compress.**

# Quick Chinese Transfer loads dictionary resources by name.
-keep class com.github.liuyueyi.quick.transfer.** { *; }
