# kotlinx.serialization — keep generated serializers for automation rule models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.taskpulse.timer.**$$serializer { *; }
-keepclassmembers class com.taskpulse.timer.** { *** Companion; }
-keepclasseswithmembers class com.taskpulse.timer.** { kotlinx.serialization.KSerializer serializer(...); }

# Room entities are referenced reflectively by generated code only; enums stored by name.
-keepclassmembers enum com.taskpulse.timer.** { *; }
