plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.shiftkeeper.app"

    compileSdk = 35

    defaultConfig {
        buildConfigField("String", "UMENG_MESSAGE_SECRET", "\"${System.getenv("UMENG_PUSH_MESSAGE_SECRET") ?: ""}\"")
        manifestPlaceholders["UMENG_MESSAGE_SECRET"] = System.getenv("UMENG_PUSH_MESSAGE_SECRET") ?: ""


        // 广告 SDK 申请下来后，只需改动这里的 applicationId 一处即可整体换包名
        applicationId = "com.shiftkeeper.app"

        minSdk = 24
        targetSdk = 34
        // 版本号规则 A.B.C.D：A 大版本 / B 小版本 / C 修复 / D 测试序号
        // 0.0.1.19 = 小版本 0.0.1 的第 19 个修复（崩溃捕获、本地友盟 SDK 全量集成）
        versionCode = 10119
        versionName = "0.0.1.19"

        // 友盟+ 广告 SDK AppKey（智能变现 U-AppWin）
        buildConfigField("String", "UMENG_APP_KEY", "\"6b1e20e476a4c90049befa0c\"")
        buildConfigField("String", "UMENG_CHANNEL", "\"appstore\"")
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 正式签名配置（keystore 位于 D:/tools/keystore）
            signingConfigs {
                create("release") {
                    storeFile = file("D:/tools/keystore/shiftkeeper.jks")
                    storePassword = "shiftkeeper2026"
                    keyAlias = "shiftkeeper"
                    keyPassword = "shiftkeeper2026"
                    // 启用 v1+v2+v3，兼容各厂商 ROM 的安装校验
                    enableV1Signing = true
                    enableV2Signing = true
                    enableV3Signing = true
                }
            }
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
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

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // 单元测试：版本规则等核心逻辑的回归保障
    testImplementation("junit:junit:4.13.2")

    // 友盟+ 广告 SDK（智能变现 U-AppWin）

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    // 友盟 SDK：来自官方离线包 libs/umeng-maven，版本固定
    // common  统计基础组件（public 组件，只装一次）
    // asms    设备标识与 zid
    // push    消息推送 U-Push
    // nns     智能推送（圈人/分群）
    // abtest  A/B 测试
    // union   广告聚合
    // uyumao  广告素材
    implementation("com.umeng.umsdk:common:10.0.2")
    implementation("com.umeng.umsdk:asms:1.8.7")
    implementation("com.umeng.umsdk:push:7.0.4")
    implementation("com.umeng.umsdk:nns:1.1.0")
    implementation("com.umeng.umsdk:abtest:1.0.1")
    implementation("com.umeng.umsdk:union:3.7.2")
    implementation("com.umeng.umsdk:uyumao:1.1.4")
}
