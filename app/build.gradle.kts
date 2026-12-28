plugins {
    id("com.android.application")
}

android {
    namespace = "com.pimentel.band9uploader"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pimentel.band9uploader"
        minSdk = 33
        targetSdk = 36
        versionCode = 76
        versionName = "2.25.0"
    }

    buildFeatures {
        buildConfig = true
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            applicationId = "com.pimentel.band9uploader"
            buildConfigField("boolean", "IS_PLAY_STORE", "false")
        }
        create("play") {
            dimension = "distribution"
            applicationId = "com.pimentel.bandkit"
            buildConfigField("boolean", "IS_PLAY_STORE", "true")
        }
    }

    // Required by IzzyOnDroid / F-Droid for clean, reproducible APKs without Google's encrypted dependency block
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (!System.getenv("KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val pitest by configurations.creating

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
    pitest("org.pitest:pitest-command-line:1.20.3")
}

// Core pure-JVM security, cryptography, BLE framing, 2FA, navigation, scheduling & N69 metadata targets.
// Fast enough (~15-30s) to enforce strict mutation gates locally and in GitHub Actions CI.
val corePitestTargetClasses = listOf(
    "com.pimentel.band9uploader.protocol.AesCcm*",
    "com.pimentel.band9uploader.protocol.XiaomiCrypto*",
    "com.pimentel.band9uploader.protocol.XiaomiPacketV2*",
    "com.pimentel.band9uploader.protocol.XiaomiEmojiMapper*",
    "com.pimentel.band9uploader.protocol.BleReconnectPolicy*",
    "com.pimentel.band9uploader.features.TotpVault*",
    "com.pimentel.band9uploader.features.GoogleMapsNavigationParser*",
    "com.pimentel.band9uploader.features.VoipCallMuteParser*",
    "com.pimentel.band9uploader.features.PcBridgeClient*",
    "com.pimentel.band9uploader.features.NotificationSchedule*",
    "com.pimentel.band9uploader.features.NotificationKeywords*",
    "com.pimentel.band9uploader.features.WatchfaceRotation",
    "com.pimentel.band9uploader.features.WatchfaceRotation\$*",
    "com.pimentel.band9uploader.n69.N69Watchface*",
)

// Extended pure-JVM suite adding protobuf codec, N69 ELF/clean-room builders, GIF decoder, and Studio config.
val fullPitestTargetClasses = corePitestTargetClasses + listOf(
    "com.pimentel.band9uploader.protocol.XiaomiProto*",
    "com.pimentel.band9uploader.features.ConfigBackup*",
    "com.pimentel.band9uploader.features.NotificationIconEncoder*",
    "com.pimentel.band9uploader.features.StudioLibrary*",
    "com.pimentel.band9uploader.n69.N69CleanRoomBuilder*",
    "com.pimentel.band9uploader.n69.Dial15LiveHook*",
    "com.pimentel.band9uploader.n69.GifFrameExtractor*",
    "com.pimentel.band9uploader.n69.PhotoLayoutConfig*",
)

fun registerPitestTask(
    taskName: String,
    taskDescription: String,
    defaultTargets: List<String>,
    reportSubdir: String,
    defaultMutationThreshold: Int,
    defaultTestStrengthThreshold: Int,
) = tasks.register<JavaExec>(taskName) {
    group = "verification"
    description = taskDescription
    dependsOn(
        "compileGithubDebugKotlin",
        "compileGithubDebugJavaWithJavac",
        "compileGithubDebugUnitTestKotlin",
        "compileGithubDebugUnitTestJavaWithJavac",
        "processGithubDebugUnitTestJavaRes",
    )
    mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
    classpath = pitest
    workingDir = projectDir

    val reportDir = layout.buildDirectory.dir("reports/$reportSubdir")
    val targetClassesProp = providers.gradleProperty("pitestTargetClasses")
        .orElse(defaultTargets.joinToString(","))
    val targetTestsProp = providers.gradleProperty("pitestTargetTests")
        .orElse("com.pimentel.band9uploader.*Test")
    val threadsProp = providers.gradleProperty("pitestThreads")
        .orElse(Runtime.getRuntime().availableProcessors().coerceIn(2, 6).toString())
    val mutationThresholdProp = providers.gradleProperty("pitestThreshold")
        .orElse(defaultMutationThreshold.toString())
    val testStrengthThresholdProp = providers.gradleProperty("pitestStrengthThreshold")
        .orElse(defaultTestStrengthThreshold.toString())

    doFirst {
        val testTask = tasks.named<Test>("testGithubDebugUnitTest").get()
        val unitTestCp = testTask.classpath.files.filter { it.exists() }
        val testClassDirs = testTask.testClassesDirs.files.toSet()
        val buildDirPath = layout.buildDirectory.get().asFile.toPath().normalize()
        val mutablePaths = unitTestCp.filter { f ->
            val p = f.toPath().normalize()
            p.startsWith(buildDirPath) &&
                f !in testClassDirs &&
                !p.toString().contains("UnitTest", ignoreCase = true) &&
                (f.isDirectory || f.name.endsWith(".jar"))
        }.ifEmpty {
            listOf(layout.buildDirectory.dir("intermediates/built_in_kotlinc/githubDebug/compileGithubDebugKotlin/classes").get().asFile)
                .filter { it.exists() }
        }

        val outDir = reportDir.get().asFile
        outDir.mkdirs()

        val cpArg = (pitest.files + unitTestCp).distinct().joinToString(",") { it.absolutePath }
        val mutableArg = mutablePaths.distinct().joinToString(",") { it.absolutePath }

        args(
            "--reportDir", outDir.absolutePath,
            "--sourceDirs", file("src/main/java").absolutePath,
            "--targetClasses", targetClassesProp.get(),
            "--targetTests", targetTestsProp.get(),
            "--classPath", cpArg,
            "--mutableCodePaths", mutableArg,
            "--mutators", "DEFAULTS",
            "--avoidCallsTo", "kotlin.jvm.internal.Intrinsics,android.util.Log",
            "--excludedMethods", "hashCode,equals,toString,copy,copy\$default",
            "--outputFormats", "HTML,XML,CSV",
            "--timestampedReports", "false",
            "--threads", threadsProp.get(),
            "--mutationThreshold", mutationThresholdProp.get(),
            "--testStrengthThreshold", testStrengthThresholdProp.get(),
            "--failWhenNoMutations", "true",
            "--includeLaunchClasspath", "false",
        )
    }
}

val pitestTask = registerPitestTask(
    taskName = "pitest",
    taskDescription = "Runs fast PITest mutation testing on core security, crypto, BLE protocol, 2FA, navigation & N69 metadata classes.",
    defaultTargets = corePitestTargetClasses,
    reportSubdir = "pitest",
    defaultMutationThreshold = 70,
    defaultTestStrengthThreshold = 75,
)

registerPitestTask(
    taskName = "pitestFull",
    taskDescription = "Runs extended PITest mutation testing across all 18 pure-JVM classes (protocol, builders, GIF engine & Studio).",
    defaultTargets = fullPitestTargetClasses,
    reportSubdir = "pitest-full",
    defaultMutationThreshold = 0,
    defaultTestStrengthThreshold = 0,
)

tasks.register("mutationTest") {
    group = "verification"
    description = "Alias for :app:pitest mutation testing task."
    dependsOn(pitestTask)
}
