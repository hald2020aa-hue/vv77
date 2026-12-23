/*
 * Modified for the independent J2K development fork (2026-11-12).
 * See FORK_CHANGELOG.md; original licenses and attribution are preserved.
 */
import org.gradle.api.tasks.Copy
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id(Plugins.androidApplication)
    kotlin(Plugins.kotlinAndroid)
    kotlin(Plugins.kapt)
    id(Plugins.kotlinParcelize)
    id(Plugins.kotlinSerialization)
    id("com.google.android.gms.oss-licenses-plugin")
    id(Plugins.googleServices) apply false
    id("com.google.firebase.crashlytics")
    id("org.jetbrains.kotlin.plugin.compose") version AndroidVersions.kotlin // this version matches your Kotlin version
}

if (gradle.startParameter.taskRequests.toString().contains("Standard")) {
    apply<com.google.gms.googleservices.GoogleServicesPlugin>()
}

// For the user-requested single APK build. Other variants retain their original ABI options.
// AI Studio is separately installable while the VNEXT 118 release stays unchanged.
val studioPreview = providers.gradleProperty("jh.studioPreview").map { it.toBoolean() }.getOrElse(false)
val arm64Only = providers.gradleProperty("jh.arm64Only").map { it.toBoolean() }.getOrElse(false)
val supportedAbis = if (arm64Only) setOf("arm64-v8a") else setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

// A design is chosen explicitly in the isolated CI checkout; default dev identity is unchanged.
val design = providers.gradleProperty("jh.design").getOrElse("neon")
val designSuffixes = mapOf("neon" to "", "cinema" to ".cinema", "ink" to ".ink", "fluid" to ".fluid", "reactor" to ".reactor")
require(design in designSuffixes) { "Unknown Manga Virus design: $design" }
if (design != "neon") {
    require(rootProject.file(".design-active").takeIf { it.isFile }?.readText()?.trim() == design) {
        "Run python3 scripts/apply_design.py $design in an isolated checkout before building"
    }
}

// A user-owned, persistent signing key is REQUIRED for in-place updates across CI runs.
// Never store private keys, passwords, or a development signing key in Git.
val updateStorePath = providers.environmentVariable("JH_UPDATE_STORE_FILE").orNull
val updateStorePassword = providers.environmentVariable("JH_UPDATE_STORE_PASSWORD").orNull
val updateAlias = providers.environmentVariable("JH_UPDATE_KEY_ALIAS").orNull
val updateKeyPassword = providers.environmentVariable("JH_UPDATE_KEY_PASSWORD").orNull
val stableUpdateSigning = listOf(updateStorePath, updateStorePassword, updateAlias, updateKeyPassword)
    .all { !it.isNullOrBlank() }

android {
    compileSdk = AndroidVersions.compileSdk
    ndkVersion = AndroidVersions.ndk

    defaultConfig {
        minSdk = AndroidVersions.minSdk
        targetSdk = AndroidVersions.targetSdk
        applicationId = "eu.kanade.tachiyomi"
        manifestPlaceholders["studioAppLabel"] = "@string/app_name"
        manifestPlaceholders["studioLauncherLabel"] = "@string/app_short_name"
        versionCode = AndroidVersions.versionCode
        versionName = AndroidVersions.versionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        multiDexEnabled = true

        buildConfigField("String", "COMMIT_COUNT", "\"${getCommitCount()}\"")
        buildConfigField("String", "BETA_COUNT", "\"${getBetaCount()}\"")
        buildConfigField("String", "COMMIT_SHA", "\"${getGitSha()}\"")
        buildConfigField("String", "BUILD_TIME", "\"${getBuildTime()}\"")
        buildConfigField("Boolean", "INCLUDE_UPDATER", "false")
        buildConfigField("String", "DESIGN_EDITION", "\"$design\"")
        buildConfigField("boolean", "BETA", "false")

        externalNativeBuild {
            cmake {
                this.arguments("-DHAVE_LIBJXL=FALSE")
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include(*supportedAbis.toTypedArray())
            isUniversalApk = !arm64Only
        }
    }

    signingConfigs {
        if (stableUpdateSigning) {
            create("jhStableUpdate") {
                storeFile = file(requireNotNull(updateStorePath))
                storePassword = requireNotNull(updateStorePassword)
                keyAlias = requireNotNull(updateAlias)
                keyPassword = requireNotNull(updateKeyPassword)
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (stableUpdateSigning) {
                signingConfig = signingConfigs.getByName("jhStableUpdate")
            }
            applicationIdSuffix = ".debugJ2K"
            versionNameSuffix = "-d${getCommitCount()}"
        }
        getByName("release") {
            applicationIdSuffix = ".j2k"
            isShrinkResources = true
            isMinifyEnabled = true
            proguardFiles("proguard-android-optimize.txt", "proguard-rules.pro")
        }
        create("beta") {
            initWith(getByName("release"))
            buildConfigField("boolean", "BETA", "true")
            versionNameSuffix = "-b${getBetaCount()}"
        }
    }

    buildFeatures {
        viewBinding = true
        compose = true
        buildConfig = true

        // Disable some unused things
        aidl = true
        renderScript = false
        shaders = false
    }

    flavorDimensions.add("default")

    productFlavors {
        create("standard") {
            buildConfigField("Boolean", "INCLUDE_UPDATER", "true")
        }
        create("dev") {
            // Preserves the exact V8 debug app package:
            // eu.kanade.tachiyomi.enhanced.debugJ2K (do not change this identity).
            applicationIdSuffix = ".enhanced" + designSuffixes.getValue(design) + if (studioPreview) ".studio" else ""
            if (studioPreview) {
                manifestPlaceholders["studioAppLabel"] = "@string/studio_preview_label"
                manifestPlaceholders["studioLauncherLabel"] = "@string/studio_preview_label"
            }
            versionCode = AndroidVersions.versionCode + 8
            versionNameSuffix = "-ai-studio-v3"
        }
    }

    lint {
        disable.addAll(listOf("MissingTranslation", "ExtraTranslation"))
        abortOnError = false
        checkReleaseBuilds = false
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.3"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    namespace = "eu.kanade.tachiyomi"
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    testImplementation("junit:junit:4.13.2")
    // Compose
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.11.4")
    implementation("androidx.compose.animation:animation:1.11.4")
    implementation("androidx.compose.ui:ui:1.11.4")
    implementation("androidx.compose.material:material:1.11.4")
    implementation("androidx.compose.material3:material3:1.5.0-alpha25")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview:1.11.4")
    debugImplementation("androidx.compose.ui:ui-tooling:1.11.4")
    implementation("com.google.accompanist:accompanist-webview:0.36.0")
    implementation("androidx.glance:glance-appwidget:1.2.0-rc01")

    // Modified dependencies
    implementation("com.github.jays2kings:subsampling-scale-image-view:7bb1a05")
    implementation("com.github.mihonapp:image-decoder:e03b81e18a")

    // Android X libraries
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.webkit:webkit:1.16.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.preference:preference:1.2.1")
    implementation("androidx.annotation:annotation:1.10.0")
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.palette:palette:1.0.0")
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("com.google.android.flexbox:flexbox:3.0.0")
    implementation("androidx.window:window:1.5.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.2.0")

    implementation("androidx.constraintlayout:constraintlayout:2.2.1")

    implementation("androidx.multidex:multidex:2.0.1")

    implementation(platform("com.google.firebase:firebase-bom:34.16.0"))

    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-crashlytics")

    val lifecycleVersion = "2.11.0"
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-common:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-process:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:$lifecycleVersion")

    // ReactiveX
    implementation("io.reactivex:rxandroid:1.2.1")
    implementation("io.reactivex:rxjava:1.3.8")
    implementation("com.jakewharton.rxrelay:rxrelay:1.2.0")

    // Coroutines
    implementation("com.fredporciuncula:flow-preferences:1.9.1")

    // V6: On-device OCR for four scripts and offline Arabic translation.
    // OCR models are bundled; translation models download once on user request.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")

    // Network client
    val okhttpVersion = "5.4.0"
    implementation("com.squareup.okhttp3:okhttp:$okhttpVersion")
    implementation("com.squareup.okhttp3:logging-interceptor:$okhttpVersion")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:$okhttpVersion")
    implementation("com.squareup.okhttp3:okhttp-brotli:$okhttpVersion")
    implementation("com.squareup.okhttp3:okhttp-zstd:$okhttpVersion")
    implementation("com.squareup.okio:okio:3.18.0")

    // Chucker
//    val chuckerVersion = "3.5.2"
//    debugImplementation("com.github.ChuckerTeam.Chucker:library:$chuckerVersion")
//    releaseImplementation("com.github.ChuckerTeam.Chucker:library-no-op:$chuckerVersion")
//    add("betaImplementation", "com.github.ChuckerTeam.Chucker:library-no-op:$chuckerVersion")

    // TEMP: diagnosing theme-swap OOM, remove once resolved
//    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")

    implementation(kotlin("reflect", version = AndroidVersions.kotlin))

    // JSON
    val kotlinSerialization = "1.11.0"
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:${kotlinSerialization}")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:${kotlinSerialization}")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json-okio:${kotlinSerialization}")

    // JavaScript engine
    implementation("com.github.zhanghai.quickjs-java:quickjs-android:547f5b1597")

    // Disk
    implementation("com.jakewharton:disklrucache:2.0.2")
    implementation("com.github.tachiyomiorg:unifile:17bec43")
    implementation("com.github.junrar:junrar:8.0.0")

    // HTML parser
    implementation("org.jsoup:jsoup:1.22.2")

    // Job scheduling
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("com.google.guava:guava:33.6.0-jre")

    implementation("com.google.android.gms:play-services-gcm:17.0.0")

    // Database
    implementation("androidx.sqlite:sqlite-ktx:2.7.0")
    implementation("com.github.requery:sqlite-android:3.49.0")
    implementation("com.github.inorichi.storio:storio-common:8be19de@aar")
    implementation("com.github.inorichi.storio:storio-sqlite:8be19de@aar")

    // Model View Presenter
    val nucleusVersion = "6.0.0"
    implementation("info.android15.nucleus:nucleus:$nucleusVersion")
    implementation("info.android15.nucleus:nucleus-support-v7:$nucleusVersion")

    // Dependency injection
    implementation("com.github.mihonapp:injekt:91edab2317")

    // Image library
    val coilVersion = "2.7.0"
    implementation("io.coil-kt:coil:$coilVersion")
    implementation("io.coil-kt:coil-gif:$coilVersion")
    implementation("io.coil-kt:coil-svg:$coilVersion")

    // Logging
    implementation("com.jakewharton.timber:timber:5.0.1")

    // Sort
    implementation("com.github.gpanther:java-nat-sort:natural-comparator-1.1")

    // UI
    val fastAdapterVersion = "5.7.0"
    implementation("com.mikepenz:fastadapter:$fastAdapterVersion")
    implementation("com.mikepenz:fastadapter-extensions-binding:$fastAdapterVersion")
    implementation("eu.davidea:flexible-adapter:5.1.0")
    implementation("eu.davidea:flexible-adapter-ui:1.0.0")
    implementation("com.nightlynexus.viewstatepageradapter:viewstatepageradapter:1.1.0")
    implementation("com.github.mthli:Slice:v1.2")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:image-coil:4.6.2")
    implementation("io.noties.markwon:linkify:4.6.2")

    implementation("com.github.chrisbanes:PhotoView:2.3.0")
    implementation("com.github.tachiyomiorg:DirectionalViewPager:1.0.0")
    implementation("com.github.florent37:ViewTooltip:f79a895")
    implementation("com.getkeepsafe.taptargetview:taptargetview:1.15.0")

    // Conductor
    val conductorVersion = "4.0.0-preview5"
    implementation("com.bluelinelabs:conductor:$conductorVersion")
    implementation("com.github.tachiyomiorg:conductor-support-preference:3.0.0")

    // Shizuku
    val shizukuVersion = "13.1.5"
    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")

    implementation(kotlin("stdlib"))

    val coroutines = "1.11.0"
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutines")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:$coroutines")

    // Text distance
    implementation("info.debatty:java-string-similarity:2.0.0")

    implementation("com.google.android.gms:play-services-oss-licenses:17.5.1")

    // TLS 1.3 support for Android < 10
    implementation("org.conscrypt:conscrypt-android:2.6.1")

    // Android Chart
    implementation("com.github.PhilJay:MPAndroidChart:v3.1.0")
}

// Pin and verify model bytes during a build instead of committing mutable download artifacts.
val fetchStudioBalloonModel by tasks.registering(Exec::class) {
    workingDir(rootProject.projectDir)
    val interpreter = if (System.getProperty("os.name").lowercase().contains("win")) "python" else "python3"
    commandLine(interpreter, "scripts/fetch_studio_balloon_model.py")
    inputs.file(rootProject.file("scripts/fetch_studio_balloon_model.py"))
    outputs.file(file("src/main/assets/studio-balloon/model_fp32.onnx"))
    outputs.upToDateWhen { false } // always validate the checksum
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(fetchStudioBalloonModel)
}

tasks {
    // See https://kotlinlang.org/docs/reference/experimental.html#experimental-status-of-experimental-api(-markers)
    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
        compilerOptions.freeCompilerArgs.addAll(
            "-Xcontext-receivers",
            "-opt-in=kotlin.Experimental",
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=kotlin.ExperimentalStdlibApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material.ExperimentalMaterialApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material.ExperimentalMaterialApi",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi",
            "-opt-in=coil.annotation.ExperimentalCoilApi",
            "-opt-in=com.google.accompanist.permissions.ExperimentalPermissionsApi",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.coroutines.InternalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )

//        if (project.findProperty("tachiyomi.enableComposeCompilerMetrics") == "true") {
//            compilerOptions.freeCompilerArgs.addAll(
//                "-P",
//                "plugin:androidx.compose.compiler.plugins.kotlin:reportsDestination=" +
//                        project.layout.buildDirectory + "/compose_metrics",
//            )
//            compilerOptions.freeCompilerArgs.addAll(
//                "-P",
//                "plugin:androidx.compose.compiler.plugins.kotlin:metricsDestination=" +
//                        project.layout.buildDirectory + "/compose_metrics",
//            )
//        }
    }

    // Duplicating Hebrew string assets due to some locale code issues on different devices
    val copyHebrewStrings = task("copyHebrewStrings", type = Copy::class) {
        from("./src/main/res/values-he")
        into("./src/main/res/values-iw")
        include("**/*")
    }

    preBuild {
        dependsOn(formatKotlin, copyHebrewStrings, fetchStudioBalloonModel)
    }
}

/** Refuse to publish a multi-APK build or an incorrectly named APK. */
tasks.register("verifySingleArm64DevApk") {
    dependsOn("assembleDevDebug")
    doLast {
        check(arm64Only) { "Use -Pjh.arm64Only=true for the requested single APK" }
        val directory = layout.buildDirectory.dir("outputs/apk/dev/debug").get().asFile
        val apks = directory.listFiles()?.filter { it.isFile && it.extension == "apk" } ?: emptyList()
        check(apks.size == 1 && apks.single().name == "app-dev-arm64-v8a-debug.apk") {
            "Expected only app-dev-arm64-v8a-debug.apk, found: ${apks.map { it.name }}"
        }
        check(apks.single().length() > 1024 * 1024) { "APK is unusually small" }
        println("SINGLE_APK_OK: ${apks.single().absolutePath} (${apks.single().length()} bytes)")
    }
}
