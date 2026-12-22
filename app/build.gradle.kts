import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Kết nối CSDL (Supabase / PostgreSQL) đọc từ db.properties ở thư mục gốc; tệp này KHÔNG được commit.
// Mẫu: db.properties.example. Không có tệp thì app báo lỗi kết nối chứ không crash.
val dbProps = Properties().apply {
    val f = rootProject.file("db.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun dbProp(key: String, default: String = ""): String =
    (dbProps.getProperty(key) ?: default).trim().replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.example.app_thongtinyte"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.app_thongtinyte"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "DB_HOST", "\"${dbProp("db.host")}\"")
        buildConfigField("int", "DB_PORT", dbProp("db.port", "5432").toIntOrNull()?.toString() ?: "5432")
        buildConfigField("String", "DB_NAME", "\"${dbProp("db.name", "postgres")}\"")
        buildConfigField("String", "DB_USER", "\"${dbProp("db.user")}\"")
        buildConfigField("String", "DB_PASSWORD", "\"${dbProp("db.password")}\"")
        buildConfigField("String", "DB_SSLMODE", "\"${dbProp("db.sslmode", "require")}\"")
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += setOf("META-INF/versions/**", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/DEPENDENCIES")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.postgresql)
    implementation(libs.zxing.core)
    implementation(libs.zxing.embedded)
    implementation(libs.material)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}