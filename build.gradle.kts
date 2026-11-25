import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "io.github.mohitgoel188"
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

dependencies {
    intellijPlatform {
        val localPath = providers.gradleProperty("platformLocalPath").get()
        if (file(localPath).exists()) {
            local(localPath)
        } else {
            create(
                providers.gradleProperty("platformType").get(),
                providers.gradleProperty("platformVersion").get(),
            )
        }
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.opentest4j:opentest4j:1.3.0")
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_25 }
}

intellijPlatform {
    buildSearchableOptions = false
    instrumentCode = false
    pluginConfiguration {
        version = project.version.toString()
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
    }
}

// The Claude Code skill under skill/ is the single source of truth: the plugin runs its
// script for session data and can install the whole skill into ~/.claude/skills.
val skillDir = layout.projectDirectory.dir("skill/jira-sessions")
val skillManifest = layout.buildDirectory.file("generated/skill/skill/jira-sessions.manifest")

val generateSkillManifest = tasks.register("generateSkillManifest") {
    val sources = fileTree(skillDir) {
        exclude("**/__pycache__/**", "**/.ruff_cache/**", "**/*.pyc")
    }
    // Locals only: the configuration cache cannot serialize references to script objects.
    val root = skillDir.asFile
    val manifest = skillManifest
    inputs.files(sources)
    outputs.file(manifest)
    doLast {
        val lines = sources.files.map { it.relativeTo(root).invariantSeparatorsPath }.sorted()
        manifest.get().asFile.apply {
            parentFile.mkdirs()
            writeText(lines.joinToString("\n", postfix = "\n"))
        }
    }
}

tasks.processResources {
    from(skillDir) {
        into("skill/jira-sessions")
        exclude("**/__pycache__/**", "**/.ruff_cache/**", "**/*.pyc")
    }
    from(generateSkillManifest) { into("skill") }
}

val skillTests = tasks.register<Exec>("skillTests") {
    description = "Runs the bundled skill's Python unit tests."
    workingDir = skillDir.asFile
    commandLine("python3", "-m", "unittest", "discover", "-s", "tests")
}

tasks.check { dependsOn(skillTests) }
