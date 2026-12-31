plugins { `kotlin-dsl` }

repositories { mavenCentral() }

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
}

// Tests are plain kotlin.test: the app-only de.bjrke.test helpers (assertAll/assertTable) are not
// on this build's classpath. useJUnitPlatform() makes kotlin("test") resolve to
// kotlin-test-junit5, which already brings junit-jupiter-engine; never declare that engine again.
// The root check runs these suites through its nested buildSrcTest Exec task, not through
// `:classes`/`:jar` alone (see build.gradle.kts).
tasks.test { useJUnitPlatform() }
