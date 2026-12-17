# Kairos Mobile R8/ProGuard-Regeln
# Bewahrt alle Kairos-Datenmodelle, Engine-Provider, Jsoup- & Gson-Klassen zuverlässig,
# während ungenutzte Icons aus material-icons-extended sauber entfernt werden.

-keep class de.kairos.** { *; }
-keep class com.nuvio.** { *; }

-dontwarn org.jsoup.**
-dontwarn com.google.gson.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
