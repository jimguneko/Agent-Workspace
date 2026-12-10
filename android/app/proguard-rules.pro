# Agent Workspace — ProGuard rules (release builds; minify is OFF in MVP, see app/build.gradle.kts).
# Kept minimal on purpose; add rules here only when minify is enabled.
-keep class com.bubu.agentworkspace.domain.model.** { *; }
-dontwarn androidx.work.**
