# R8 / ProGuard keep rules for Samsung OneUI Design & SESL reflection bridges
-keep class androidx.reflect.** { *; }
-keep class dev.rikka.tools.refine.** { *; }
-dontwarn android.app.SemActivityOptions
-dontwarn android.view.SemView
-dontwarn com.samsung.android.**
