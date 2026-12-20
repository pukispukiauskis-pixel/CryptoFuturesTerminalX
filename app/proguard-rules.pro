# Keep CFT X models and networking classes safe during R8 minification
-keep class com.cftx.terminal.data.update.** { *; }
-keep class com.cftx.terminal.data.api.** { *; }
-dontwarn okio.**
-dontwarn okhttp3.**
