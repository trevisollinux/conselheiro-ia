# Mantém o código do próprio app legível nos logs de diagnóstico (FailLog) e seguro para Glance / WorkManager
-keep class com.trevisolli.agendawidget.** { *; }
-dontwarn com.trevisolli.agendawidget.**

# Vosk e JNA (carregados via JNI/reflexão para ativação por voz)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**

# JavaMail / Jakarta Activation (IMAP carregado dinamicamente por nome de classe)
-keep class javax.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.sun.mail.** { *; }
-keep class com.sun.activation.** { *; }
-keep class myjava.awt.** { *; }
-keep class org.apache.harmony.** { *; }
-dontwarn javax.activation.**
-dontwarn com.sun.mail.**
-dontwarn java.beans.**
-dontwarn javax.security.sasl.**
-dontwarn myjava.awt.**
-dontwarn org.apache.harmony.**

# Jetpack Glance (widgets e ActionCallbacks instanciados por reflexão)
-keep class * implements androidx.glance.appwidget.action.ActionCallback { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
