plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.sqldelight) apply false
    alias(libs.plugins.googleServices) apply false
    alias(libs.plugins.detekt)
    alias(libs.plugins.kover)
    alias(libs.plugins.ktlint)
}

dependencies {
    kover(project(":core"))
    kover(project(":shared"))
}

kover {
    reports {
        verify {
            // Seuils du cahier des charges, section 11.1 : 80 % sur la logique partagée.
            rule { minBound(80) }
        }
        filters {
            excludes {
                classes("*.BuildConfig", "*.ComposableSingletons*", "*_Factory", "*.db.*Queries*")
                packages("dev.assami.signaltrack.shared.platform.android", "dev.assami.signaltrack.shared.platform.ios", "dev.assami.signaltrack.shared.remote")
            }
        }
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("config/detekt.yml"))
    source.setFrom(
        "core/src/commonMain/kotlin",
        "shared/src/commonMain/kotlin",
        "composeApp/src/commonMain/kotlin",
    )
}

// NF-13 : style vérifié par ktlint sur tous les modules et les scripts Gradle (règles dans .editorconfig).
allprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        version.set(rootProject.libs.versions.ktlint)
        // Code généré (SQLDelight, ressources Compose) : hors contrôle.
        filter { exclude { it.file.invariantSeparatorsPath.contains("/build/") } }
    }
}

// Kable et supabase-kt tirent des androidx qui exigent compileSdk 37 / AGP 9.1 : on reste sur les versions compatibles 36.
subprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "androidx.core" && requested.name in setOf("core", "core-ktx")) {
                useVersion(
                    libs.versions.androidx.core
                        .get(),
                )
            }
            if (requested.group == "androidx.lifecycle") {
                useVersion(
                    libs.versions.androidx.lifecycle
                        .get(),
                )
            }
        }
    }
}
