# kotlinx.serialization / Ktor / supabase-kt
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class dev.assami.signaltrack.**$$serializer { *; }
-dontwarn org.slf4j.**
-dontwarn io.ktor.**
# SQLCipher
-keep class net.zetetic.database.** { *; }
# Glance / WorkManager (réflexion)
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver
