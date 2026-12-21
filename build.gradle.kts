import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spring.dependency.management) apply false
}

val catalog = libs
val javaVersion = catalog.versions.java.get().toInt()
val springBootPluginId = catalog.plugins.spring.boot.get().pluginId
val dependencyManagementPluginId = catalog.plugins.spring.dependency.management.get().pluginId

subprojects {
    apply(plugin = "java")
    apply(plugin = springBootPluginId)
    apply(plugin = dependencyManagementPluginId)

    group = "dev.pk"
    version = "0.0.1-SNAPSHOT"

    repositories {
        mavenCentral()
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(javaVersion))
        }
    }

    dependencies {
        "implementation"(catalog.spring.boot.starter.actuator)
        "implementation"(catalog.spring.boot.starter.opentelemetry)
        "implementation"(catalog.spring.boot.starter.webmvc)

        "developmentOnly"(catalog.spring.boot.devtools)

        "testImplementation"(catalog.spring.boot.starter.test)
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}
