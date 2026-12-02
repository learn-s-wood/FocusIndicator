plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.learnswood.focusindicator.demo"
    compileSdk = 33

    defaultConfig {
        applicationId = "io.github.learnswood.focusindicator.demo"
        // 与功能库保持一致：Demo 不引入任何要求更高 minSdk 的组件
        minSdk = 17
        targetSdk = 33
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }
}

dependencies {
    implementation(project(":focusindicator"))
    // 可选伴生库：滚动列表“焦点不动、列表动”跟随编排，api 传递暴露 recyclerview 1.2.1（minSdk 14，不冲突）
    implementation(project(":focusindicator-follow"))
    // 仅用于演示 tab 内容按 Fragment 拆分；1.3.6 的 minSdk 为 14，不与 minSdk 17 冲突
    implementation("androidx.fragment:fragment-ktx:1.3.6")
    // 演示代码用到 ContextCompat；显式声明，不靠 fragment-ktx 的传递依赖
    implementation("androidx.core:core:1.5.0")
}
