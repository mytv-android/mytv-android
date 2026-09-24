-keepclasseswithmembers class * {
    native <methods>;
}
-keep class com.whl.quickjs.**{*;}

# smbj 依赖的 JDK 可选类（Kerberos/GSS/SASL）在 Android 上不存在，R8 仅需忽略告警
-dontwarn com.hierynomus.**
-dontwarn net.engio.**
-dontwarn org.slf4j.**
-dontwarn javax.security.sasl.**
-dontwarn com.sun.security.**