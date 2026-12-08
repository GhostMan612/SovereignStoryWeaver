# SovereignStoryWeaver release rules (referenced by app/build.gradle.kts).
# WO-008 H1: R8 must not strip the Godot bridge. requestVoiceTurn() is only
# invoked by name from GDScript (@UsedByGodot) and the plugin/fragment are
# reached reflectively by the Godot engine, so keep them explicitly.
-keep class com.sovereign.storyweaver.godot.StoryWeaverGodotPlugin { *; }
-keep class com.sovereign.storyweaver.godot.StoryWeaverGodotFragment { *; }
-keepclassmembers class * {
    @org.godotengine.godot.plugin.UsedByGodot <methods>;
}

# Declared in AndroidManifest and instantiated by the framework by name.
-keep class com.sovereign.storyweaver.audio.StoryPlaybackService { *; }

# Bundled SQLite driver loads its JNI library by name (androidx.sqlite);
# keep the native bridge classes/names stable under R8.
-keep class androidx.sqlite.** { native <methods>; }
-keepclasseswithmembernames class * {
    native <methods>;
}
