plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Rust çekirdeğin ürettiği dosyalar (core/derle-android.sh bunları buraya yazar).
val uretilenKotlin = layout.buildDirectory.dir("uretilen/kotlin").get().asFile
val uretilenJni = layout.buildDirectory.dir("uretilen/jniLibs").get().asFile
val uretilenAssets = layout.buildDirectory.dir("uretilen/assets").get().asFile
val veriKlasoru = rootProject.layout.projectDirectory.dir("../veri")

// veri/stil (stil.json, glyph, sprite) ve veri/yasak-bolgeler.geojson APK assets'ine kopyalanır.
val veriVarliklari by tasks.registering(Copy::class) {
    from(veriKlasoru.dir("stil")) { into("stil") }
    from(veriKlasoru.file("yasak-bolgeler.geojson"))
    into(uretilenAssets)
}

val cekirdekKontrol by tasks.registering {
    val dosya = File(uretilenKotlin, "com/avsessisozx/motorota/core/motorota_core.kt")
    doLast {
        if (!dosya.exists()) {
            throw GradleException(
                "Rust çekirdek bağlantıları yok. Önce çalıştır: " +
                    "core/derle-android.sh android/app/build/uretilen/jniLibs android/app/build/uretilen/kotlin"
            )
        }
    }
}

tasks.named("preBuild") { dependsOn(veriVarliklari, cekirdekKontrol) }

// versionCode her CI çalışmasında artar (güncellemeler üst üste kurulur); 0.3.0 için en az 300.
val surumKodu = 300 + (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val surumAdi = "0.3.0"

android {
    namespace = "com.avsessisozx.motorota"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.avsessisozx.motorota"
        minSdk = 26
        targetSdk = 36
        versionCode = surumKodu
        versionName = surumAdi
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GIT_SURUM", "\"${System.getenv("GITHUB_SHA")?.take(7) ?: "yerel"}\"")
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // Sabit imza: güncellemeler üst üste kurulabilsin diye. Kişisel kullanım içindir.
    signingConfigs {
        create("sabit") {
            storeFile = rootProject.file("imza/motorota.jks")
            storePassword = "motorota-imza"
            keyAlias = "motorota"
            keyPassword = "motorota-imza"
        }
    }

    buildTypes {
        // Test derlemesi (debug) İstanbul test paketini (veri-test) indirir.
        getByName("debug") {
            signingConfig = signingConfigs.getByName("sabit")
            buildConfigField("Boolean", "VERI_TEST", "true")
        }
        getByName("release") {
            buildConfigField("Boolean", "VERI_TEST", "false")
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sabit")
        }
    }
    // Enstrümantasyon testleri kullanıcıya giden derlemenin aynısında koşar.
    testBuildType = "release"

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("main") {
            java.srcDir(uretilenKotlin)
            kotlin.srcDir(uretilenKotlin)
            jniLibs.srcDir(uretilenJni)
            assets.srcDir(uretilenAssets)
        }
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    implementation("com.stadiamaps.ferrostar:core:0.59.0")
    implementation("com.stadiamaps.ferrostar:ui-compose:0.59.0")
    implementation("com.stadiamaps.ferrostar:ui-maplibre:0.59.0")
    implementation("com.stadiamaps.ferrostar:ui-formatters:0.59.0")
    implementation("io.github.rallista:valhalla-mobile:0.6.6")
    implementation("io.github.rallista:valhalla-models:0.6.0")
    implementation("io.github.rallista:valhalla-models-config:0.6.0")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose-android:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.02.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
