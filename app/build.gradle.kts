import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// The only number to change for a release. Android refuses an update whose versionCode is not higher,
// so the code is derived from the name: 1.2.3 becomes 10203.
val appVersion = "1.3.0"
val appVersionCode = appVersion.split('.').map(String::toInt).let { parts ->
    require(parts.size == 3 && parts.all { it in 0..99 }) { "appVersion must look like 1.2.3 with parts up to 99" }
    parts[0] * 10_000 + parts[1] * 100 + parts[2]
}

// The upload key and its passwords stay outside the repository. See docs/DEVELOPMENT.md.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use(::load) }

val integrationOnJvm = providers.gradleProperty("integrationOnJvm").isPresent

android {
    namespace = "dev.violet.music"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersion
        buildConfigField("String", "UPDATE_REPOSITORY", "\"PhantomRunner/androind-music-player\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // One code base, two apps. Name, icon and colours are in src/<edition>/res. An applicationId never changes:
    // phones would treat the result as a different app and stop updating.
    flavorDimensions += "edition"
    productFlavors {
        create("observer") { applicationId = "dev.violet.music" }
        create("standard") {
            applicationId = "dev.violet.player"
            isDefault = true
        }
        configureEach { resValue("string", "application_id", applicationId!!) }
    }

    signingConfigs {
        if (keystoreFile.exists()) create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without a key the build still works and produces an unsigned package.
            signingConfig = signingConfigs.findByName("release")
        }
        // The published build. Uses the debug key of this machine unless keystore.properties exists.
        create("personal") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isDebuggable = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["androidTest"].assets.srcDir("schemas")
    // Runs the instrumented tests on Robolectric when no device is at hand: -PintegrationOnJvm
    if (integrationOnJvm) {
        sourceSets["test"].java.srcDir("src/androidTest/java")
        sourceSets["debug"].assets.srcDir("schemas")
    }
    // Per-language bundles would break the in-app language list in system settings.
    bundle.language.enableSplit = false
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all {
        it.maxParallelForks = 3
        it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        // These need real decoders, audio output, the system MediaStore or a main thread that is not the test's own.
        if (integrationOnJvm) it.filter {
            for (name in listOf("Gapless", "PlaybackIntegration", "PlaybackRecovery", "SoftTransition", "MediaStoreScanner", "OfflineAcceptance",
                "CollectionUi", "PlaylistTrackPicker", "PlaylistCover",
                "LibraryExperienceUiTest.returning", "LibraryExperienceUiTest.fullCollection"))
                excludeTestsMatching("*.$name*")
        }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

/** Every debug key is different, so a build from another computer could not update installed apps. */
abstract class VerifySigningKey : DefaultTask() {
    @get:Internal abstract val keyFile: RegularFileProperty
    @get:Internal abstract val storePassword: Property<String>
    @get:Internal abstract val keyAlias: Property<String>
    @get:Internal abstract val keyPassword: Property<String>
    @get:InputFile abstract val expected: RegularFileProperty

    @TaskAction
    fun verify() {
        val file = keyFile.get().asFile
        if (!file.exists()) throw GradleException("Signing key not found: $file. See UPDATING.md.")
        val store = runCatching { KeyStore.getInstance(file, storePassword.get().toCharArray()) }
            .getOrElse { throw GradleException("storePassword is wrong or $file is damaged: ${it.message}") }
        val certificate = store.getCertificate(keyAlias.get())
            ?: throw GradleException("No key named ${keyAlias.get()} in $file")
        runCatching { store.getKey(keyAlias.get(), keyPassword.get().toCharArray()) }
            .onFailure { throw GradleException("keyPassword is wrong: ${it.message}") }
        val actual = MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }
        if (actual != expected.get().asFile.readText().trim()) throw GradleException(
            "This key differs from the one that signed the published versions, so Android would refuse the update.\n" +
                "Key: $file\nIts SHA-256: $actual\nRestore the original key as described in UPDATING.md."
        )
    }
}

val verifySigningKey = tasks.register<VerifySigningKey>("verifySigningKey") {
    val config = android.buildTypes.getByName("personal").signingConfig
    keyFile.set(config?.storeFile)
    storePassword.set(config?.storePassword)
    keyAlias.set(config?.keyAlias)
    keyPassword.set(config?.keyPassword)
    expected.set(layout.projectDirectory.file("signing-certificate.sha256"))
}
tasks.configureEach {
    val signed = name.endsWith("PersonalBuild") || (name.endsWith("ReleaseBuild") && keystoreFile.exists())
    if (name.startsWith("pre") && signed) dependsOn(verifySigningKey)
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    // Align app/test serialization: Room migration bundles require the 1.8.x runtime ABI.
    implementation(platform(libs.serialization.bom))
    implementation(libs.serialization.json)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.room.runtime)
    implementation(libs.room.paging)
    ksp(libs.room.compiler)
    implementation(libs.paging.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.guava)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.coil.compose)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test)
    if (integrationOnJvm) {
        testImplementation(libs.androidx.test.runner)
        testImplementation(libs.room.testing)
        testImplementation(libs.androidx.test.espresso)
    }
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.test.manifest)
}
