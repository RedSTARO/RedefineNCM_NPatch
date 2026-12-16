-dontwarn io.github.libxposed.annotation.**
-dontwarn androidx.annotation.**
# The NPatch parent loader defines a, b, ... in the root package. Keep all our
# shortened names in a separate namespace even when R8 chooses a single dex.
-repackageclasses 'com.redstar.redefinencm.internal'
# Coroutines locates these across a module class loader, not a normal app loader.
-keep interface kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keep interface kotlinx.coroutines.CoroutineExceptionHandler { *; }
-keep class kotlinx.coroutines.android.AndroidExceptionPreHandler { *; }
-keep,allowoptimization class com.redstar.redefinencm.HostRuntime
-keep,allowoptimization class com.redstar.redefinencm.ui.PlayerScreenKt
# Make the KMP entry points verifiable in the optimized APK as well as debug.
-keep,allowoptimization class com.leejlredstar.redefinencm.kmp.ui.screen.NowPlayingScreenKt
-keep,allowoptimization class com.leejlredstar.redefinencm.kmp.ui.screen.LandscapeNowPlayingKt
-keep,allowoptimization class com.leejlredstar.redefinencm.kmp.ui.amll.NativeAmllScreenKt
-keep,allowoptimization class com.leejlredstar.redefinencm.kmp.ui.component.AutoHideMiniPlayerControllerKt
-keep,allowoptimization class com.redstar.redefinencm.amll.AmllLyricViewportKt
-keep,allowoptimization class com.redstar.redefinencm.lyrics.LyricsRepository
-keep,allowoptimization class com.redstar.redefinencm.playback.AndroidPlaybackPort
-keep,allowoptimization public class com.redstar.redefinencm.NcmModule {
    public <init>();
    public void onModuleLoaded(...);
    public void onPackageReady(...);
}
