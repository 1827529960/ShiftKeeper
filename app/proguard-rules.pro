# 保留 kotlinx.serialization 生成的序列化器
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.shiftkeeper.app.core.** {
    *** Companion;
}
-keepclasseswithmembers class com.shiftkeeper.app.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# 友盟+ 广告 SDK
-dontwarn com.umeng.**
-keep class com.umeng.** {*;}
-keep public class **.R$* {
    public static final int *;
}
-keep class * implements java.io.Serializable

# 混淆时保留行号，便于读崩溃堆栈
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
