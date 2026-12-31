# PocketIDE ProGuard / R8 keep rules
# Note: release minify stays off by default to preserve LGPL-2.1 relinking
# and dynamic reflection inside Chaquopy, ECJ, D8, Rhino, and LuaJ.

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# kotlinx.serialization models & generated serializers
-keepclassmembers class com.pocketcode.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.pocketcode.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Android services & isolated run-engine hosts
-keep class com.pocketcode.app.data.workspace.run.host.** { *; }
-keep class com.pocketcode.app.preview.PreviewService { *; }
-keep class com.pocketcode.app.data.update.InstallStatusReceiver { *; }

# Sora Editor (LGPL-2.1, unmodified)
-keep class io.github.rosemoe.sora.** { *; }
-dontwarn io.github.rosemoe.sora.**

# Termux terminal emulator & JNI
-keep class com.termux.terminal.** { *; }
-keep class com.termux.view.** { *; }

# Embedded language engines (Chaquopy, Rhino, LuaJ, ECJ, D8)
-keep class com.chaquo.python.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.luaj.** { *; }
-keep class org.eclipse.jdt.** { *; }
-keep class com.android.tools.r8.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.eclipse.jdt.**
-dontwarn com.android.tools.r8.**

# Start.io (StartApp) In-App SDK
-keep class com.startapp.** { *; }
-dontwarn com.startapp.**

# Unity LevelPlay (ironSource) Mediation SDK
-keep class com.unity3d.mediation.** { *; }
-keep class com.ironsource.** { *; }
-dontwarn com.unity3d.mediation.**
-dontwarn com.ironsource.**
