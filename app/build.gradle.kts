import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.sounddeck"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.sounddeck"
        minSdk = 26
        targetSdk = 36
        versionCode = 22
        versionName = "0.17.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs {
        getByName("debug") { storeFile = rootProject.file(".local/debug.keystore") }
    }
    buildTypes { release {
        isMinifyEnabled = false
        // Retain the existing installation identity; this distribution uses the development key.
        signingConfig = signingConfigs.getByName("debug")
    } }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { abortOnError = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.04.01"))
    implementation("androidx.activity:activity-compose:1.12.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.04.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Keep this development signing key in the project, without touching the user's global debug key.
val generateDebugKey by tasks.registering(Exec::class) {
    val key = rootProject.file(".local/debug.keystore")
    onlyIf { !key.exists() }
    doFirst { key.parentFile.mkdirs() }
    commandLine("${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-keystore", key.absolutePath,
        "-storepass", "android", "-keypass", "android", "-alias", "androiddebugkey", "-dname",
        "CN=Android Debug,O=Android,C=US", "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000")
}
tasks.matching { it.name == "validateSigningDebug" }.configureEach { dependsOn(generateDebugKey) }

abstract class VerifyOfflineManifest : DefaultTask() {
    @get:InputFile abstract val manifest: RegularFileProperty

    @TaskAction fun verify() {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val nodes = factory.newDocumentBuilder().parse(manifest.get().asFile).getElementsByTagName("*")
        val allowed = setOf("BLUETOOTH", "BLUETOOTH_CONNECT", "POST_NOTIFICATIONS",
            "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_CONNECTED_DEVICE").map { "android.permission.$it" } +
            "dev.sounddeck.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        val androidNs = "http://schemas.android.com/apk/res/android"
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as Element
            val name = node.getAttributeNS(androidNs, "name")
            if (node.tagName.startsWith("uses-permission")) {
                check(name in allowed) { "Unexpected permission in merged manifest: $name" }
            }
            if (node.tagName == "application") {
                check(node.getAttributeNS(androidNs, "allowBackup") == "false") { "Disable application backup" }
            }
            if (node.tagName == "service") {
                check(node.getAttributeNS(androidNs, "permission") != "android.permission.BIND_ACCESSIBILITY_SERVICE") {
                    "Accessibility service forbidden: $name"
                }
            }
        }
    }
}

androidComponents.onVariants { variant ->
    val suffix = variant.name.replaceFirstChar { it.uppercaseChar() }
    val merged = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    val verify = tasks.register<VerifyOfflineManifest>("verify${suffix}OfflineManifest") {
        manifest.set(merged)
    }
    tasks.matching { it.name in setOf("assemble$suffix", "lint$suffix", "test${suffix}UnitTest") }
        .configureEach { dependsOn(verify) }
}


