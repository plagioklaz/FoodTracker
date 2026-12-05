# Сохраняем классы Gemini AI и Kotlin Serialization/Coroutines
-keep class com.google.ai.client.generativeai.** { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}
-dontwarn org.json.**
