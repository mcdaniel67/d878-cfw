# osmdroid loads some classes reflectively and references optional APIs
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
