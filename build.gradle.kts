buildscript {
    dependencies {
        // AGP 9 has built-in Kotlin and forbids applying the
        // org.jetbrains.kotlin.android plugin; the KGP version it runs
        // (2.5.0, the catalog's `kotlin` version) is selected by putting
        // the plugin on the top-level buildscript classpath instead.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.asset.pack) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
