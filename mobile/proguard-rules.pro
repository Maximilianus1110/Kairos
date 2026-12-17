# Kairos Mobile R8/ProGuard-Regeln
# Bewahrt Kairos, Jsoup, Gson und OkHttp vollständig,
# während ungenutzte Material-Icons und Compose-Klassen sauber entfernt werden.

-keep class de.kairos.** { *; }
-keep class com.nuvio.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.google.gson.** { *; }
-keep class okhttp3.** { *; }

-dontwarn org.jsoup.**
-dontwarn com.google.gson.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
