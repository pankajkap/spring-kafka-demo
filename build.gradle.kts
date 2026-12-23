import io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.JavaExec
import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spring.dependency.management) apply false
}

val catalog = libs
val javaVersion = catalog.versions.java.get().toInt()
val springBootPluginId = catalog.plugins.spring.boot.get().pluginId
val dependencyManagementPluginId = catalog.plugins.spring.dependency.management.get().pluginId
val libraryModules = setOf("order-schemas")
val avroAppModules = setOf(
    "order-producer",
    "kstreams-stateless",
    "kstreams-aggregations",
    "kstreams-windowing",
    "kstreams-joins",
)

subprojects {
    apply(plugin = "java")

    group = "dev.pk"
    version = "0.0.1-SNAPSHOT"

    repositories {
        mavenCentral()
        maven("https://packages.confluent.io/maven/") {
            content {
                includeGroup("io.confluent")
            }
        }
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(javaVersion))
        }
    }

    // Security overrides for transitive dependencies with published CVEs.
    val lz4JavaVersion = catalog.versions.lz4.java.get()
    val snappyJavaVersion = catalog.versions.snappy.java.get()
    val jackson2Version = catalog.versions.jackson2.get()
    val guavaVersion = catalog.versions.guava.get()
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            when ("${requested.group}:${requested.name}") {
                "at.yawk.lz4:lz4-java" -> {
                    useVersion(lz4JavaVersion)
                    because("Fixes CVE-2026-106449, CVE-2026-106450, CVE-2026-106451")
                }
                "org.xerial.snappy:snappy-java" -> {
                    useVersion(snappyJavaVersion)
                    because("Fixes CVE-2026-93451, CVE-2026-108106, CVE-2026-116590")
                }
                "com.fasterxml.jackson.core:jackson-core",
                "com.fasterxml.jackson.core:jackson-databind" -> {
                    useVersion(jackson2Version)
                    because("Fixes CVE-2026-89425, CVE-2026-89407, CVE-2026-91777, CVE-2026-68497, CVE-2026-91776, CVE-2026-83557, CVE-2026-19032")
                }
                "com.google.guava:guava" -> {
                    useVersion(guavaVersion)
                    because("Fixes CVE-2026-102554")
                }
            }
        }
    }

    if (name !in libraryModules) {
        apply(plugin = springBootPluginId)
        apply(plugin = dependencyManagementPluginId)

        extensions.configure<DependencyManagementExtension> {
            imports {
                mavenBom(catalog.spring.cloud.dependencies.get().toString())
            }
        }

        dependencies {
            "implementation"(catalog.spring.boot.starter.actuator)
            "implementation"(catalog.spring.boot.starter.opentelemetry)
            "implementation"(catalog.spring.boot.starter.webmvc)

            "developmentOnly"(catalog.spring.boot.devtools)

            "testImplementation"(catalog.spring.boot.starter.test)
        }
    }

    if (name in avroAppModules) {
        tasks.withType<Test>().configureEach {
            systemProperty("org.apache.avro.SERIALIZABLE_PACKAGES", "dev.pk.order.avro")
        }
        tasks.withType<JavaExec>().configureEach {
            systemProperty("org.apache.avro.SERIALIZABLE_PACKAGES", "dev.pk.order.avro")
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}
