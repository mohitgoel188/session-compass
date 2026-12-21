import org.jetbrains.changelog.Changelog
import org.jetbrains.changelog.markdownToHTML
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
    id("org.jetbrains.changelog") version "2.5.0"
}

group = "io.github.mohitgoel188"

// -PlocalChannel=true appends the git commit count (1.0.0 -> 1.0.0.17) so every commit is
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
        // Optional at runtime (see plugin.xml): resumes sessions when Air is not installed.
        // Tasks & Contexts is read through its own class loader (TaskManagerTicket).
        bundledPlugins("org.jetbrains.plugins.terminal")
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.opentest4j:opentest4j:1.3.0")
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_25
        // Real Java default methods: no DefaultImpls stubs, which the Plugin Verifier would
        // report as overriding experimental/deprecated platform interface methods.
        jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
    }
}

intellijPlatform {
    buildSearchableOptions = false
    instrumentCode = false
    pluginConfiguration {
        version = project.version.toString()

        // The Marketplace description is the README section between these markers.
        description = providers.fileContents(layout.projectDirectory.file("README.md")).asText.map {
            val start = "<!-- Plugin description -->"
            val end = "<!-- Plugin description end -->"
            with(it.lines()) {
                if (!containsAll(listOf(start, end))) {
                    throw GradleException("Plugin description section not found in README.md:\n$start ... $end")
                }
                subList(indexOf(start) + 1, indexOf(end)).joinToString("\n").let(::markdownToHTML)
            }
        }

        val changelog = project.changelog // local variable for configuration cache compatibility
        changeNotes = providers.gradleProperty("pluginVersion").map { pluginVersion ->
            with(changelog) {
                renderItem(
                    (getOrNull(pluginVersion) ?: getUnreleased()).withHeader(false).withEmptySections(false),
                    Changelog.OutputType.HTML,
                )
            }
        }

        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
    }

    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
        // A pre-release label (1.1.0-beta.1) publishes to that Marketplace release channel.
        channels = providers.gradleProperty("pluginVersion")
            .map { listOf(it.substringAfter('-', "").substringBefore('.').ifEmpty { "default" }) }
    }

    pluginVerification {
        ides {
            // -PverifyIde=/Applications/PyCharm.app checks against an installed IDE instead of
            // downloading the recommended set (several GB).
            val localIde = providers.gradleProperty("verifyIde").orNull
            if (localIde != null) local(file(localIde)) else recommended()
        }
    }
}

changelog {
    groups.empty()
    repositoryUrl = providers.gradleProperty("pluginRepositoryUrl")
    versionPrefix = ""
}

// -Pdemo: adds src/demo (DemoCaptureActivity) and runs the sandbox IDE on the invented demo in
// docs/demo, capturing Marketplace screenshots and video frames into build/demo-capture.
// Never use -Pdemo for a release build.
val demo = providers.gradleProperty("demo").isPresent
val demoRoot = providers.gradleProperty("demoRoot").getOrElse("/Users/Shared/session-compass-demo")
if (demo) {
    sourceSets.main {
        kotlin.srcDir("src/demo/kotlin")
        resources.srcDir("src/demo/resources")
    }
}

val makeDemo = tasks.register<Exec>("makeDemo") {
    description = "Writes the invented demo repos and transcripts used for screenshots."
    commandLine("python3", "docs/demo/make_demo.py", demoRoot)
}

tasks.runIde {
    if (demo) {
        dependsOn(makeDemo)
        val capture = layout.buildDirectory.dir("demo-capture").get().asFile
        doFirst { capture.deleteRecursively() }
        args("$demoRoot/acme-shop")
        environment("CLAUDE_CONFIG_DIR", "$demoRoot/claude")
        environment("SESSION_COMPASS_HOME", "$demoRoot/state")
        jvmArgs(
            "-Dsessioncompass.capture=${capture.absolutePath}",
            "-Didea.trust.all.projects=true",
            "-Dide.show.tips.on.startup.default.value=false",
            "-Djb.privacy.policy.text=<!--999.999-->",
            "-Djb.consents.confirmation.enabled=false",
            "-Dide.mac.message.dialogs.as.sheets=false",
            "-Didea.initially.ask.config=never",
        )
    }
}

// The Claude Code skill under skill/ ships inside the plugin; "Install Session Compass Skill"
// copies it into ~/.claude/skills. Its Python tests and the Kotlin tests share the
// transcript fixtures in skill/session-compass/tests/fixtures.
val skillDir = layout.projectDirectory.dir("skill/session-compass")
val skillManifest = layout.buildDirectory.file("generated/skill/skill/session-compass.manifest")
val skillExcludes = arrayOf("**/__pycache__/**", "**/.ruff_cache/**", "**/*.pyc", "tests/**")

val generateSkillManifest = tasks.register("generateSkillManifest") {
    val sources = fileTree(skillDir) { exclude(*skillExcludes) }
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

// Release jars carry no empty folders (e.g. a stale package folder left by a -Pdemo build).
tasks.jar { includeEmptyDirs = false }

tasks.processResources {
    from(skillDir) {
        into("skill/session-compass")
        exclude(*skillExcludes)
    }
    from(generateSkillManifest) { into("skill") }
}

tasks.test {
    systemProperty("sessioncompass.fixtures", skillDir.dir("tests/fixtures").asFile.absolutePath)
    // -PrealSmoke=<claude projects dir> also indexes real transcripts (RealTranscriptSmokeTest).
    providers.gradleProperty("realSmoke").orNull?.let { systemProperty("sessioncompass.realSmoke", it) }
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
val pluginId = "io.github.mohitgoel188.sessioncompass"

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
            |    <name>Session Compass</name>
            |  </plugin>
            |</plugins>
            |""".trimMargin(),
        )
        println("published $pluginVersion -> ${outDir.resolve("updatePlugins.xml").toPath().toUri()}")
    }
}
