
# SMB (smbj): usa riflessione/annotazioni (mbassador). Di Bouncy Castle usa solo le classi "leggere"
# (org.bouncycastle.crypto) tramite BCSecurityProvider: R8 tiene da solo quelle che servono.
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn sun.security.**
