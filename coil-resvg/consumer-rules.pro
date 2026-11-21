# JNA accesses these classes and members from native code and reflection.
# https://github.com/java-native-access/jna/blob/master/www/FrequentlyAskedQuestions.md#jna-on-android
-dontwarn java.awt.*
-keep class com.sun.jna.* { *; }
-keep class * extends com.sun.jna.* { *; }
-keepclassmembers class * extends com.sun.jna.* { public *; }
# JNA resolves these interface method names to exported C symbol names.
-keep interface com.hashsequence.coilresvg.ResvgLibrary { *; }
