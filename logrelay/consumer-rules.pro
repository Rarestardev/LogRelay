# LogRelay v2 Consumer ProGuard / R8 Rules
# Automatically applied to consuming Android applications when minifyEnabled = true.

-keepattributes Signature, RuntimeVisibleAnnotations, AnnotationDefault

# Preserve Gson serialized payload and request models
-keep class com.rarestardev.logrelay.model.** { *; }

# Preserve Room entities, DAOs, and Database implementations
-keep class com.rarestardev.logrelay.database.** { *; }

# Preserve enum values() and valueOf(String) for Gson & Room serialization
-keepclassmembers enum com.rarestardev.logrelay.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve public LogRelay SDK API surfaces
-keep public class com.rarestardev.logrelay.core.** { public protected *; }
-keep public class com.rarestardev.logrelay.network.** { public protected *; }
-keep public class com.rarestardev.logrelay.anr.** { public protected *; }
-keep public class com.rarestardev.logrelay.privacy.** { public protected *; }
-keep public class com.rarestardev.logrelay.breadcrumbs.** { public protected *; }
-keep public class com.rarestardev.logrelay.session.** { public protected *; }
-keep public class com.rarestardev.logrelay.crash.** { public protected *; }
-keep public class com.rarestardev.logrelay.metadata.** { public protected *; }
-keep public class com.rarestardev.logrelay.serialization.** { public protected *; }
-keep public class com.rarestardev.logrelay.queue.** { public protected *; }
