# NetPulse Pro ProGuard rules
-keep class org.snmp4j.** { *; }
-keep class com.jcraft.jsch.** { *; }
-keep class org.xbill.DNS.** { *; }
-dontwarn org.snmp4j.**
-dontwarn com.jcraft.jsch.**
-dontwarn org.xbill.DNS.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
