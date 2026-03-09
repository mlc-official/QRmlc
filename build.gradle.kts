// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false

}

allprojects {
    repositories {
//        mavenCentral() // 核心：ZXing依赖的仓库，不可少
//        maven { url = uri("https://maven.aliyun.com/repository/public/") } // 国内镜像（可选，加速下载）
    }
}

