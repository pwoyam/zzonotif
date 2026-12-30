# OkHttp / Conscrypt optional classes
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# Keep notification listener service entry points
-keep class com.zzonotif.service.NotificationRelayService { *; }
-keep class com.zzonotif.service.SmsReceiver { *; }
-keep class com.zzonotif.service.BootReceiver { *; }
