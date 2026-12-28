import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// 从 local.properties 读取本机私有配置（该文件已被 .gitignore 忽略，不会进版本库）。
// 用途：Gitee 访问令牌等账号级凭据 —— 源码与仓库里一律不留明文。
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) {
        f.inputStream().use { load(it) }
    }
}

/** 读取 local.properties 里的字符串项，没有就用默认值 */
fun localSecret(key: String, default: String = ""): String =
    (localProps.getProperty(key) ?: default).trim()

android {
    namespace = "com.shiftkeeper.app"

    compileSdk = 35

    defaultConfig {
        // Gitee 访问令牌：来自 local.properties 的 gitee.token，源码与仓库里没有明文
        buildConfigField("String", "GITEE_TOKEN", "\"${localSecret("gitee.token")}\"")


        // 需要整体换包名时，改这里的 applicationId 即可
        applicationId = "com.shiftkeeper.app"

        minSdk = 24
        targetSdk = 34
        // 版本号规则 A.B.C.D：A 大版本 / B 小版本 / C 修复 / D 测试序号
        // versionCode = A*10000000 + B*100000 + C*1000 + D（0.1.0.0 -> 100000）
        // 0.1.1.0：设置页可手动配置服务端地址与端口（两栏，端口默认 45679）
        // 0.1.1.1：与服务端握手成功后自动配置 IP 与端口（写入设置页两栏）
        // 0.1.2.0：未排班人员显示「未排班」；设置页「服务端连接」移到「关于」之后
        versionCode = 102000
        versionName = "0.1.2.0"

    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 正式签名配置：路径与口令优先读 local.properties 的 keystore.*（不进版本库），
            // 构建前在 local.properties 里配好 keystore.*（仓库不带签名文件与口令）。
            signingConfigs {
                create("release") {
                    storeFile = file(localSecret("keystore.path"))
                    storePassword = localSecret("keystore.storePassword")
                    keyAlias = localSecret("keystore.keyAlias")
                    keyPassword = localSecret("keystore.keyPassword")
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


    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
