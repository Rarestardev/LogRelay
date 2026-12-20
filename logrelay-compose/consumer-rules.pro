# LogRelay Compose Consumer ProGuard / R8 Rules
-keep public class com.rarestardev.logrelay.compose.** { public protected *; }
-keepclassmembers enum com.rarestardev.logrelay.compose.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
