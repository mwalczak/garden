# kotlinx.serialization, OkHttp, Coil and the rest bring their own rules.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# From the Credential Manager documentation: its Google Play provider is found by name.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
