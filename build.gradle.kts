import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "io.github.mohitgoel188"

// -PlocalChannel=true appends the git commit count (0.2.0 -> 0.2.0.17) so every commit is
// a newer version to the IDE's updater; releases keep the plain pluginVersion.
val localChannel = providers.gradleProperty("localChannel").map { it.toBoolean() }.getOrElse(false)
version = providers.gradleProperty("pluginVersion").get().let { base ->
    if (!localChannel) {
        base
    } else {
        val commits = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
            .standardOutput.asText.get().trim()
        "$base.$commits"
    }
}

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

// Local update channel: PyCharm polls dist/updatePlugins.xml (Settings | Plugins | ⚙ |
// Manage Plugin Repositories) and offers or installs each new build. Run through the git
// hooks in .githooks/ (installed by scripts/install-git-hooks.sh) with -PlocalChannel=true.
val pluginId = "io.github.mohitgoel188.air-jira-sessions"

tasks.register("publishLocal") {
    description = "Copies the plugin zip into dist/ and writes dist/updatePlugins.xml for the IDE."
    val zip = tasks.buildPlugin.flatMap { it.archiveFile }
    val outDir = layout.projectDirectory.dir(providers.gradleProperty("localRepoDir").getOrElse("dist")).asFile
    val pluginVersion = project.version.toString()
    val sinceBuild = providers.gradleProperty("pluginSinceBuild").get()
    val id = pluginId // locals only: the configuration cache cannot serialize script objects
    inputs.file(zip)
    outputs.dir(outDir)
    doLast {
        outDir.mkdirs()
        outDir.listFiles { f -> f.name.endsWith(".zip") }?.forEach { it.delete() }
        val source = zip.get().asFile
        val target = source.copyTo(outDir.resolve(source.name), overwrite = true)
        outDir.resolve("updatePlugins.xml").writeText(
            """
            |<?xml version="1.0" encoding="UTF-8"?>
            |<plugins>
            |  <plugin id="$id" url="${target.toPath().toUri()}" version="$pluginVersion">
            |    <idea-version since-build="$sinceBuild"/>
            |    <name>Air Jira Sessions</name>
            |  </plugin>
            |</plugins>
            |""".trimMargin(),
        )
        println("published $pluginVersion -> ${outDir.resolve("updatePlugins.xml").toPath().toUri()}")
    }
}
