plugins {
    `kotlin-dsl`
}

// The generator has NO dependencies — not Gson, not kotlinx-serialization, and above all not
// Node. `./gradlew :shared:build` on a fresh clone with only a JDK must produce the same
// Tokens.kt as CI does. A JSON reader small enough to own is cheaper than that guarantee is
// to lose (see Json.kt).

kotlin {
    jvmToolchain(21)
}

gradlePlugin {
    plugins {
        create("designTokens") {
            id = "com.example.vault.design-tokens"
            implementationClass = "com.example.vault.buildlogic.tokens.DesignTokensPlugin"
            displayName = "Appreciation Vault design tokens"
            description = "Generates Kotlin and CSS from shared/design/*.json, and fails the build on key parity, colour maths, or WCAG AA."
        }
    }
}
