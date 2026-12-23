import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.SourceSetContainer

description = "Shared Apache Avro schemas and generated SpecificRecord models for Order KStreams modules"

plugins {
    `java-library`
}

val avroTools = configurations.create("avroTools") {
    // Jetty 9.4.x is EOL and only used by avro-tools' RPC/tether CLI commands, not `compile schema`.
    exclude(group = "org.eclipse.jetty")
}

dependencies {
    api(libs.avro)
    avroTools(libs.avro.tools)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

val avroSourceDir = layout.projectDirectory.dir("src/main/avro")
val avroOutputDir = layout.buildDirectory.dir("generated/sources/avro/java/main")

val generateAvro = tasks.register<JavaExec>("generateAvro") {
    group = "code generation"
    description = "Generates Java SpecificRecord classes from Avro .avsc schemas in dependency order"

    inputs.dir(avroSourceDir)
    outputs.dir(avroOutputDir)

    classpath = avroTools
    mainClass.set("org.apache.avro.tool.Main")

    doFirst {
        val output = avroOutputDir.get().asFile
        output.deleteRecursively()
        output.mkdirs()

        val orderedDirs = listOf("common", "event", "derived")
        val schemaFiles = orderedDirs.flatMap { subdir ->
            avroSourceDir.dir(subdir).asFile
                .listFiles { file -> file.isFile && file.extension == "avsc" }
                ?.sortedBy { it.name }
                ?: emptyList()
        }

        require(schemaFiles.isNotEmpty()) { "No .avsc schema files found under ${avroSourceDir.asFile}" }

        args(
            listOf("compile", "-string", "-bigDecimal", "schema") +
                schemaFiles.map { it.absolutePath } +
                listOf(output.absolutePath)
        )
    }
}

extensions.configure<SourceSetContainer> {
    named("main") {
        java.srcDir(generateAvro.map { avroOutputDir.get().asFile })
    }
}

tasks.named<Test>("test") {
    systemProperty("org.apache.avro.SERIALIZABLE_PACKAGES", "dev.pk.order.avro")
}
