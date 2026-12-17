-keepattributes *Annotation*, InnerClasses, Signature, Exceptions, EnclosingMethod
-dontwarn kotlinx.serialization.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.itos.coui.**

-keep class com.lihuan.bili.MainActivity { *; }
-keep class com.lihuan.bili.BiliApp { *; }
-keep class com.lihuan.bili.player.PlaybackService { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}
-keep,includedescriptorclasses class **$$serializer { *; }
