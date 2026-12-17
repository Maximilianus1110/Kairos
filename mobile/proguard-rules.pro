# Kairos Mobile R8/ProGuard-Regeln
# Bewahrt Kairos, Jsoup (HTML-Parser & Selektoren) und Gson vollständig,
# während ungenutzte Material-Icons und Compose-Klassen sauber entfernt werden.

-keep class de.kairos.** { *; }
-keep class com.nuvio.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.google.gson.** { *; }

-dontwarn org.jsoup.**
-dontwarn com.google.gson.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
