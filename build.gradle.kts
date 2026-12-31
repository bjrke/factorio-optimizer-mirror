import com.diffplug.spotless.LineEnding
import de.bjrke.factorio.optimizer.buildlogic.devServer
import de.bjrke.factorio.optimizer.buildlogic.dumpPrototypes
import de.bjrke.factorio.optimizer.buildlogic.sanitizePrototypes
import de.bjrke.factorio.optimizer.buildlogic.stopDevServer
import de.bjrke.factorio.optimizer.buildlogic.substituteKotlinStringValues
import de.bjrke.factorio.optimizer.buildlogic.updateImages
import de.bjrke.factorio.optimizer.buildlogic.updateSprites
import org.gradle.api.internal.tasks.testing.filter.DefaultTestFilter

plugins {
    kotlin("multiplatform") version libs.versions.kotlin
    kotlin("plugin.js-plain-objects") version libs.versions.kotlin
    alias(libs.plugins.spotless)
    alias(libs.plugins.detekt)
}

group = "de.bjrke.factorio"

version = "1.0"

repositories { mavenCentral() }

/**
 * Substitutes `${key}` placeholders while the copy runs, escaping values for Kotlin string
 * literals.
 *
 * It reads a [MapProperty] instead of closing over the providers, because a `filter {}` lambda
 * captures the build script and the configuration cache rejects script object references.
 */
class ReplaceValues(private val values: MapProperty<String, String>) :
    Transformer<String?, String> {
    override fun transform(line: String) = substituteKotlinStringValues(line, values.get())
}

// CI starts from a fresh checkout on every pipeline and must not restore task
// results from an earlier commit, so every compile, test and analysis really
// runs. Only `buildSrc` (a separate build, unaffected by this block) may use the
// build cache there. Local builds keep their cache, which is enabled in
// `gradle.properties` and not disabled by this switch.
val isCi = providers.gradleProperty("CI").isPresent

tasks.withType<Task>().configureEach { if (isCi) outputs.cacheIf { false } }

/**
 * `git rev-parse …` as a provider, so it runs when a task needs the value, not while configuring.
 */
private fun gitRevParse(vararg args: String) =
    providers
        .exec { commandLine("git", "rev-parse", *args) }
        .standardOutput
        .asText
        .map(String::trim)

/** The commit's timestamp: deterministic per commit, which the configuration cache relies on. */
private val buildDate =
    providers
        .environmentVariable("CI_COMMIT_TIMESTAMP")
        .orElse(
            providers
                .exec { commandLine("git", "show", "-s", "--format=%cI", "HEAD") }
                .standardOutput
                .asText
                .map(String::trim),
        )
        .orElse("unknown")

private val buildCommit =
    providers
        .environmentVariable("CI_COMMIT_SHORT_SHA")
        .orElse(gitRevParse("--short", "HEAD"))
        .orElse("unknown")

private val buildBranch =
    providers
        .environmentVariable("CI_COMMIT_REF_NAME")
        .orElse(gitRevParse("--abbrev-ref", "HEAD"))
        .orElse("unknown")

private val generatedKotlinDir = layout.buildDirectory.dir("generated/commonMain/kotlin")
private val generatedResourcesDir = layout.buildDirectory.dir("generated/jsMain/resources")

// The values are inputs rather than `expand` arguments, which would be read while
// configuring: a per-commit `System.getenv` or a frozen `Instant.now` would make
// the configuration cache useless and leave a stale BuildInfo.kt behind.
val buildInfo =
    objects.mapProperty(String::class.java, String::class.java).apply {
        put("date", buildDate)
        put("commit", buildCommit)
        put("branch", buildBranch)
    }

val generateBuildInfo =
    tasks.register<Copy>("generateBuildInfo") {
        group = "build"
        description = "Generates BuildInfo.kt (commit date, git commit, branch) into commonMain"
        from("buildSrc/templates")
        rename("BuildInfo.kt.template", "BuildInfo.kt")
        into(generatedKotlinDir.map { it.dir("de/bjrke/factorio/optimizer") })
        inputs.property("values", buildInfo)
        filter(ReplaceValues(buildInfo))
    }

val generateLicenseResource =
    tasks.register<Copy>("generateLicenseResource") {
        group = "build"
        description = "Copies LICENSE into the jsMain resources so the web UI can display it"
        from("LICENSE")
        into(generatedResourcesDir)
        rename("LICENSE", "LICENSE.txt")
    }

kotlin {
    jvmToolchain { languageVersion.set(JavaLanguageVersion.of(25)) }

    js {
        binaries.executable()
        browser { commonWebpackConfig { cssSupport { enabled.set(true) } } }
    }

    jvm()

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuildInfo.map { generatedKotlinDir.get().asFile })
            dependencies { implementation(libs.kotlinx.serialization.json) }
        }

        commonTest { dependencies { implementation(kotlin("test")) } }

        jsMain {
            resources.srcDir(generateLicenseResource.map { generatedResourcesDir.get().asFile })
            dependencies {
                implementation(libs.kotlin.js.plain.objects)
                // kotlin-wrappers 2026.12.5 needs Kotlin 2.5, plugin.js-plain-objects and
                // explicit CSSOM imports: wrapper types (ErrorInfo, RefObject, CSSOM types) carry
                // kotlinx.js.JsPlainObject, while CSS enum values/functions/constants need their
                // own web.cssom.*, web.cssom.functions.* and web.cssom.constants.* imports. Do
                // not mark our own React props interfaces @JsPlainObject: react.Props is not a
                // plain object and the plugin rejects that supertype. Declare npm packages with
                // npm(...) directly; implementation(npm(...)) is deprecated in Kotlin 2.5.
                implementation(dependencies.platform(libs.kotlin.wrappers.bom))
                // Minifies the production bundle; see webpack.config.d/02-esbuild-minify.js.
                npm("esbuild-loader", "4.5.0")
                // https://mvnrepository.com/artifact/org.jetbrains.kotlin-wrappers/kotlin-emotion-react
                implementation("org.jetbrains.kotlin-wrappers:kotlin-emotion-react")
                // https://mvnrepository.com/artifact/org.jetbrains.kotlin-wrappers/kotlin-tanstack-react-router
                implementation("org.jetbrains.kotlin-wrappers:kotlin-tanstack-react-router")
            }
        }

        jsTest {
            dependencies {
                implementation(kotlin("test-js"))
                npm("@testing-library/react", "16.3.3")
                npm("@testing-library/dom", "10.4.2")
            }
        }

        jvmTest { dependencies { implementation(kotlin("test")) } }
    }
}

private val jvmProfileDir = layout.buildDirectory.dir("profiles/jvmTest")

/**
 * The whole-material blueprint sweep is a manual stress run that is not part of the normal suites:
 * it costs minutes, so `jvmTest` skips it unless `-Pbenchmark` is passed. `-Pprofile` attaches JFR
 * to whatever `jvmTest` runs, so the two can be combined.
 */
private val benchmarkTest =
    "de.bjrke.factorio.optimizer.common.blueprint.printing.BlueprintBenchmarkTest"

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
    reports { html.required.set(true) }

    if (providers.gradleProperty("benchmark").isPresent) {
        outputs.upToDateWhen { false }
    } else {
        filter { excludeTestsMatching(benchmarkTest) }
    }

    if (providers.gradleProperty("profile").isPresent) {
        // One recording across all test cases: maxParallelForks=1 puts every case in one forked
        // JVM, whose %p filename is the merged recording. StartFlightRecording does not create
        // profileDir, so doFirst creates it and clears stale PIDs. JFR truncates stacks at 64
        // frames; deep Kotlin call chains need the larger stackdepth to keep callers.
        maxParallelForks = 1
        outputs.upToDateWhen { false }
        val profileDir = jvmProfileDir.get().asFile
        doFirst {
            profileDir.deleteRecursively()
            profileDir.mkdirs()
        }
        jvmArgs(
            "-XX:StartFlightRecording=filename=${profileDir.resolve("jvmTest-%p.jfr")},settings=profile,dumponexit=true",
            "-XX:FlightRecorderOptions=stackdepth=1024",
        )
    }

    // A build-script exclude still applies when the run is narrowed with `--tests`, so naming
    // the sweep directly would match nothing. Once the task knows its command-line includes, drop
    // the excludes; the public TestFilter does not expose them, hence the internal
    // DefaultTestFilter cast, read by the test executer after these doFirst actions.
    doFirst {
        (filter as? DefaultTestFilter)
            ?.takeIf { it.commandLineIncludePatterns.isNotEmpty() }
            ?.setExcludePatterns()
    }
}

// Detekt's KMP support registers the type-resolved `detektMainJvm`/`detektTestJvm`
// tasks but does not wire them into `check`, so do that explicitly. Those two analyse
// commonMain/commonTest with jvmMain/jvmTest; the plugin's plain `detekt` pass over all
// of `src` is dropped from `check` because it repeats that work, and the JS sets get
// their own light per-source-set tasks instead. `detekt` still exists for a one-off
// whole-tree run, so `check` now analyses each source set exactly once.
//
// `buildSrc` is a separate build and the root only drives it through `classes`/`jar`,
// so its tests run as a nested build using the current Gradle distribution (the wrapper
// would make CI download a distribution it does not cache). `--no-daemon` keeps the
// nested invocation from leaving a second daemon behind; the task has no outputs, so
// every `check` runs the tests.
tasks.register<Exec>("buildSrcTest") {
    group = "verification"
    description = "runs the buildSrc test suite"

    val gradleBinary = gradle.gradleHomeDir?.resolve("bin/gradle")?.absolutePath ?: "./gradlew"
    commandLine(gradleBinary, "--no-daemon", "-p", "buildSrc", "test")
}

tasks.named("check") {
    dependsOn(
        "buildSrcTest",
        "detektMainJvm",
        "detektTestJvm",
        "detektJsMainSourceSet",
        "detektJsTestSourceSet",
    )
}

tasks.register<JavaExec>("run") {
    group = "run"
    description = "run the CLI version of the factorio optimizer"
    mainClass.set("de.bjrke.factorio.optimizer.jvm.CliOptimizerKt")
    kotlin {
        val main = targets["jvm"].compilations["main"]
        dependsOn(main.compileAllTaskName)
        classpath({ main.output.allOutputs.files }, { configurations["jvmRuntimeClasspath"] })
    }
}

tasks.register("devServer") {
    group = "application"
    description =
        "builds the development site and serves it on http://localhost:8080, detached from gradle"
    dependsOn("jsBrowserDevelopmentExecutableDistribution")

    // The task action runs from the configuration cache and must not close over the build script,
    // so it captures these locals instead of the script properties.
    val port = providers.gradleProperty("port").getOrElse("8080")
    val devSiteDir = layout.buildDirectory.dir("dist/js/developmentExecutable").get().asFile
    val devServerDir = layout.projectDirectory.dir(".gradle/dev-server").asFile

    doLast { devServer(devSiteDir, devServerDir, port) }
}

tasks.register("stopDevServer") {
    group = "application"
    description = "stops the dev servers started by devServer"

    val devServerDir = layout.projectDirectory.dir(".gradle/dev-server").asFile
    doLast { stopDevServer(devServerDir) }
}

spotless {
    // Spotless resolves its default `GIT_ATTRIBUTES_FAST_ALLSAME` policy with JGit while
    // Gradle stores the configuration cache, because `FormatExtension` hands each
    // `SpotlessTask` a `project.provider { … }` that the store has to evaluate. That reads
    // `.git/HEAD`, `.git/config`, the refs and gitconfig into the fingerprint, and a CI
    // checkout has a detached HEAD whose content is the commit SHA, so every pipeline
    // discarded the entry (`cannot be reused because file '.git/HEAD' has changed`). The
    // repository has no `.gitattributes`, so git resolves to LF anyway; `UNIX` states that
    // and keeps the formatter identical on every platform.
    lineEndings = LineEnding.UNIX
    kotlin {
        // Target the source trees instead of the equivalent `src/**/*.kt` string
        // globs: Spotless turns a glob into `project.fileTree(projectDir)` plus an
        // include, which Gradle resolves while configuring, and the resolved file
        // collection then becomes a configuration cache fingerprint. Every Kotlin
        // add or edit would discard the entry and report "an input to unknown location
        // has changed" (ConfigurationCacheFingerprint$WorkInputs); the explicit
        // source-tree targets cover the same files without that fingerprint.
        target(
            layout.projectDirectory.dir("src").asFileTree.matching { include("**/*.kt") },
            layout.projectDirectory.dir("buildSrc").asFileTree.matching { include("**/*.kt") },
        )
        targetExclude("buildSrc/build/**")
        ktfmt().kotlinlangStyle()
    }
    kotlinGradle { ktfmt().kotlinlangStyle() }
}

// Known analysis noise: detekt analyses commonMain/commonTest with jvmMain/jvmTest as one
// fragment and reports "compiler errors found during analysis" for each expect/actual pair though
// the code compiles (detekt issue #9602); prove a real compile failure with jvmTest. After a
// package move, a FileNotFoundException for a jar entry that no longer exists can come from a
// stale analysis index: stop the daemon and rerun rather than editing code.
detekt {
    source.setFrom(files("src"))
    buildUponDefaultConfig = true
    config.setFrom(files("config/detekt/detekt.yml"))
}

private val factorioDir: File
    get() =
        File(
            System.getProperty("user.home"),
            ".steam/steam/steamapps/common/Factorio",
        )

private val imgDir = "src/jsMain/resources/icons"
private val prototypesDir = "src/commonMain/resources/prototypes"

tasks.register("updateImages") {
    group = "factorio"
    description =
        "copies and optimizes new or significantly changed icons from the factorio steam installation"

    val iconsDir = project.rootDir.resolve(imgDir)
    val sources =
        project.fileTree(factorioDir.resolve("data")) {
            include("**/graphics/icons/**/*.png")
        }

    doLast {
        updateImages(iconsDir, sources)
    }
}

tasks.register("dumpPrototypes") {
    group = "factorio"
    description =
        "dumps data.raw for the base game and the Space Age DLC mods from the factorio steam installation"

    // The task action runs from the configuration cache and must not close over the build script,
    // so it captures these locals instead.
    val outputDir = layout.projectDirectory.dir(prototypesDir).asFile
    val rawDir = layout.buildDirectory.dir("prototype-dump").get().asFile
    val binary = factorioDir.resolve("bin/x64/factorio")

    doLast { dumpPrototypes(binary, rawDir, outputDir) }
}

tasks.register("sanitizePrototypes") {
    group = "factorio"
    description = "strips the prototype dumps down to the data the optimizer uses"

    val outputDir = layout.projectDirectory.dir(prototypesDir).asFile
    val rawDir = layout.buildDirectory.dir("prototype-dump").get().asFile

    doLast { sanitizePrototypes(rawDir, outputDir) }
}

tasks.register("updateSprites") {
    group = "factorio"
    description = "bakes the blueprint preview's entity art from the factorio steam installation"

    // The task action runs from the configuration cache and must not close over the build script,
    // so it captures these locals instead.
    val outputDir = project.rootDir.resolve("src/jsMain/resources/sprites")
    val rawDir = layout.buildDirectory.dir("prototype-dump").get().asFile
    val artRoot = factorioDir.resolve("data")

    doLast { updateSprites(rawDir, artRoot, outputDir) }
}

tasks.named("updateSprites") { mustRunAfter("dumpPrototypes") }

tasks.register("updateGameData") {
    group = "factorio"
    description = "refreshes all generated game data from the factorio steam installation"
    dependsOn("dumpPrototypes", "updateImages", "updateSprites")
}
