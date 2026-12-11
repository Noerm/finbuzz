import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "com.normans.financetracker"
    compileSdk {
        // Compose 1.13 needs Android API 37.1 (a minor SDK release).
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.normans.financetracker"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key only so a release build can be installed for the cold-start check.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        // flatMapLatest is stable in practice; opt in once instead of annotating every call site.
        optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

/**
 * Fails the build when the merged manifest asks for anything beyond AndroidX's app-private receiver
 * permission, or declares a notification listener (PRD §8.5 and §11, agents/kiro.md). Slice 3 adds
 * the listener service to [allowNotificationListener] and nothing else.
 */
abstract class VerifyManifestPermissionsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:Input
    abstract val allowedPermissions: ListProperty<String>

    @get:Input
    abstract val allowNotificationListener: Property<Boolean>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = factory.newDocumentBuilder().parse(mergedManifest.get().asFile)
        val androidNs = "http://schemas.android.com/apk/res/android"
        val problems = mutableListOf<String>()
        val requested = mutableListOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val name = (nodes.item(i) as org.w3c.dom.Element).getAttributeNS(androidNs, "name")
                requested += name
                if (name !in allowedPermissions.get()) problems += "forbidden <$tag> $name"
            }
        }
        val services = doc.getElementsByTagName("service")
        for (i in 0 until services.length) {
            val service = services.item(i) as org.w3c.dom.Element
            val guard = service.getAttributeNS(androidNs, "permission")
            if (guard == "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" && !allowNotificationListener.get()) {
                problems += "notification listener service ${service.getAttributeNS(androidNs, "name")} (slice 3 only)"
            }
        }
        report.get().asFile.apply {
            parentFile.mkdirs()
            writeText((listOf("requested:") + requested + listOf("problems:") + problems).joinToString("\n"))
        }
        if (problems.isNotEmpty()) {
            throw GradleException("Merged manifest check failed:\n" + problems.joinToString("\n") { "  - $it" })
        }
    }
}

val verifyManifestPermissions = tasks.register("verifyManifestPermissions") {
    group = "verification"
    description = "Checks every variant's merged manifest for forbidden permissions."
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val verify = tasks.register<VerifyManifestPermissionsTask>("verify${name}ManifestPermissions") {
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            allowedPermissions.set(
                variant.applicationId.map { listOf("$it.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION") }
            )
            allowNotificationListener.set(false)
            report.set(layout.buildDirectory.file("reports/manifest-permissions/${variant.name}.txt"))
        }
        verifyManifestPermissions.configure { dependsOn(verify) }
    }
}

tasks.matching { it.name == "check" }.configureEach { dependsOn(verifyManifestPermissions) }

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.savedstate)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.coroutines.android)
    // Text extraction from PDF statements on the device (slice 5); no rendering, no network.
    implementation(libs.pdfbox.android)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
