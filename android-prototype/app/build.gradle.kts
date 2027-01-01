import groovy.json.JsonSlurper
import java.time.LocalDate

plugins {
    id("com.android.application")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
}

android {
    namespace = "com.roadprints.capture"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { noCompress += "bin" }
    sourceSets.getByName("main").assets.srcDir("../../canonical-a-roads-v5")
    sourceSets.getByName("main").assets.srcDir("../../reference-data/all-road-coverage")
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildFeatures { buildConfig = true }
    // Private synthetic acceptance sandbox. Never changes debug/release identity or gate.
    buildTypes.create("acceptance") {
        initWith(buildTypes.getByName("debug"))
        applicationIdSuffix = ".milepostacceptance"
        versionNameSuffix = "-synthetic-acceptance"
        matchingFallbacks += listOf("debug")
    }
    testBuildType = if (providers.gradleProperty("ownerRehearsal").isPresent) "debug" else "acceptance"
    defaultConfig {
        applicationId = "com.roadprints.capture"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 353
        versionName = "0.25.307"
    }
}

dependencies {
    implementation("net.sf.geographiclib:GeographicLib-Java:2.1")
    implementation(platform("com.google.firebase:firebase-bom:34.4.0"))
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("com.google.firebase:firebase-perf")
    implementation("androidx.core:core:1.15.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    implementation("com.google.android.gms:play-services-location:21.3.0")
}

val stableKeystore = System.getenv("ROADPRINTS_DEBUG_KEYSTORE")
val stableStorePassword = System.getenv("ROADPRINTS_DEBUG_STORE_PASSWORD")
val stableKeyAlias = System.getenv("ROADPRINTS_DEBUG_KEY_ALIAS")
val stableKeyPassword = System.getenv("ROADPRINTS_DEBUG_KEY_PASSWORD")
if (stableKeystore != null && stableStorePassword != null && stableKeyAlias != null && stableKeyPassword != null) {
    android.signingConfigs.create("stableDebug") {
        storeFile = file(stableKeystore)
        storePassword = stableStorePassword
        keyAlias = stableKeyAlias
        keyPassword = stableKeyPassword
    }
    android.buildTypes.getByName("debug") { signingConfig = android.signingConfigs.getByName("stableDebug") }
}

// A failed external serving gate still permits all offline regression tests.
// Packaging never sets this property and always runs the complete suite.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    // Mock Transport fixtures still work. Any real public reference connection fails before opening a URL.
    systemProperty("roadprints.referenceNetworkDisabled", "true")
    // Gradle daemon system properties are not implicitly inherited by forked Test JVMs.
    providers.systemProperty("robolectric.offline").orNull?.let {
        systemProperty("robolectric.offline", it)
    }
    providers.systemProperty("robolectric.dependency.dir").orNull?.let {
        systemProperty("robolectric.dependency.dir", it)
    }
    providers.gradleProperty("roadprintsPreviewDir").orNull?.let {
        systemProperty("roadprints.previewDir", rootProject.file(it).absolutePath)
    }
    if (providers.gradleProperty("ncnOfflineChecks").orNull == "true") {
        exclude("**/NcnNationalTest*", "**/NcnUiTest*")
    }
}


// The sandbox has no Firebase project/client and must not upload measurements.
tasks.configureEach {
    if (name.contains("Acceptance") && (name.endsWith("GoogleServices") || name.contains("Crashlytics"))) enabled = false
}
dependencies {
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Keep the offline history in step with the same version used by the Android package.
val notesFile = layout.projectDirectory.file("src/main/assets/release-notes.json")
val appCode = requireNotNull(android.defaultConfig.versionCode)
val appName = requireNotNull(android.defaultConfig.versionName)
val verifyReleaseNotes by tasks.registering {
    group = "verification"
    description = "Check the offline What's new log against the Android version."
    inputs.file(notesFile)
    inputs.property("versionCode", appCode)
    inputs.property("versionName", appName)
    doLast {
        val document = JsonSlurper().parse(notesFile.asFile, "UTF-8") as Map<*, *>
        check(document["schema_version"] == 1) { "Unsupported release-notes.json schema" }
        val codes = mutableSetOf<Int>()
        for (item in document["releases"] as List<*>) {
            val row = item as Map<*, *>
            val code = row["version_code"] as Int
            check(code > 0 && codes.add(code)) { "Duplicate or invalid release code $code" }
            val name = row["version_name"] as String
            check(name.isNotBlank() && (code != appCode || name == appName)) {
                "Expected release-notes.json version $appName for build $appCode"
            }
            LocalDate.parse(row["release_date"] as String)
            val changes = row["changes"] as List<*>
            check(changes.isNotEmpty() && changes.all { change ->
                change is Map<*, *> && !((change["title"] as? String).isNullOrBlank()) &&
                    !((change["description"] as? String).isNullOrBlank())
            }) { "Add a title and description to release-notes.json for build $code" }
        }
        check(appCode in codes) { "Add release-notes.json entry for $appName (build $appCode) before packaging" }
    }
}
tasks.named("preBuild") { dependsOn(verifyReleaseNotes) }
