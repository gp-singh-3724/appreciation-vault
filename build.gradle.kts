// Plugins are declared once here with a version and applied (without a version) in the
// modules that need them. Declaring `com.android.library` as well would put a second copy
// of AGP on the classpath and break the multiplatform variant's resolution.
plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.sqldelight) apply false
}
