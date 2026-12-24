# The core finds these by name: JNA reads fields and methods of the bindings, and the library
# exports a function named after NativeHost.
-keep class com.sun.jna.** { *; }
-keep class org.sonorahq.sonora.core.** { *; }
-keep class org.sonorahq.sonora.model.NativeHost { *; }
-dontwarn java.awt.**
