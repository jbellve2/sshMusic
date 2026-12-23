# Regles de R8 per a la versió release.

# JSch carrega les implementacions criptogràfiques (com.jcraft.jsch.jce.*) per reflexió.
-keep class com.jcraft.jsch.** { *; }
-keep class com.jcraft.jzlib.** { *; }

# JSch fa referència a classes opcionals que no existeixen a Android
# (BouncyCastle, junixsocket, JNA, SLF4J, GSS...).
-dontwarn org.bouncycastle.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.slf4j.**
-dontwarn com.sun.jna.**
-dontwarn org.apache.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.**
