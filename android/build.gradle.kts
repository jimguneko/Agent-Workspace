// Top-level build file — Agent Workspace
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    // WAJIB sejak Kotlin 2.0 saat Compose aktif — tanpanya build gagal
    // "Compose Compiler Gradle plugin is required" (run 2, 11 Des 2026).
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
    id("com.google.dagger.hilt.android") version "2.52" apply false
    id("com.google.devtools.ksp") version "2.0.20-1.0.25" apply false
}
