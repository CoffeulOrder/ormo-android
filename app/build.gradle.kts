import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.sentry.android.gradle")
}

// 연결 키: 저장소 맨 위의 ormo-keys.txt(git 제외, "키:값")에 적으면 빌드가 읽는다.
// gradle 속성(-P 또는 gradle.properties)이 있으면 그 값이 우선. 토큰이 들어 있는 파일이라 커밋하지 않는다.
val ormoKeys = Properties().apply {
    val file = rootProject.file("ormo-keys.txt")
    if (file.exists()) file.reader(Charsets.UTF_8).use { load(it) }
}
fun ormoKey(name: String): String? =
    ((project.findProperty(name) as String?) ?: ormoKeys.getProperty(name))?.trim()?.takeIf { it.isNotEmpty() }

// app/google-services.json 에서 읽은 Firebase 값 (아래 defaultConfig 에서 채우고 debug 빌드 타입에서도 쓴다)
var firebaseValues: Map<String, String?> = emptyMap()

android {
    namespace = "com.ormo.customer"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.ormo.customer"
        // 갤럭시 S8(Android 9)에서도 돌려 보려고 8.0(API 26)부터. 디자인 명세에 최소 버전 요구가 없어 가정한 값.
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.1.1"

        // ---- 백엔드 연결 모드 (M8) ----
        // 인증·회원·이메일 인증은 실제 BE(Coffeul/Backend)와 계약이 맞춰져 있다 → 켜면 진짜 서버로 간다.
        // 매장·메뉴·주문·결제·알림 설정은 BE 에 아직 없는 부분이 있어(BE_GAP_M8.md) 가짜 서버(fake/)를 그대로 쓴다.
        //   ./gradlew :app:installDebug -Pormo.realAuth=true [-Pormo.apiBaseUrl=http://10.0.2.2:8080/api/v1]
        // 에뮬레이터에서 내 PC 의 서버는 10.0.2.2 로 보인다.
        //   ./gradlew :app:installDebug -Pormo.realBackend=true   ← 인증 + 매장·메뉴·주문·결제(개발 서버 DEV-1)까지 전부 실서버 (알림 설정만 가짜)
        val realBackend = (project.findProperty("ormo.realBackend") as String?)?.toBoolean() ?: false
        val realAuth = realBackend || ((project.findProperty("ormo.realAuth") as String?)?.toBoolean() ?: false)
        val apiBaseUrl = (project.findProperty("ormo.apiBaseUrl") as String?) ?: if (realBackend) "https://api.orso.it.kr/api/v1" else "http://10.0.2.2:8080/api/v1"
        buildConfigField("boolean", "USE_FAKE_AUTH", (!realAuth).toString())
        buildConfigField("boolean", "USE_FAKE_BACKEND", (!realBackend).toString())
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")

        // ---- 푸시 알림(FCM) ----
        // Firebase 콘솔의 안드로이드 앱 설정 값. app/google-services.json 에서 읽는다 (Google Services 플러그인은 쓰지 않는다).
        // 파일이 없으면 푸시는 꺼진 채로 앱이 그대로 동작한다. gradle 속성(ormo.fcm.appId/apiKey/projectId/senderId)이 있으면 그 값이 우선.
        val googleServices = file("google-services.json").takeIf { it.exists() }?.let {
            @Suppress("UNCHECKED_CAST")
            groovy.json.JsonSlurper().parse(it) as Map<String, Any?>
        }
        @Suppress("UNCHECKED_CAST")
        val gsProject = googleServices?.get("project_info") as? Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val gsClient = (googleServices?.get("client") as? List<Map<String, Any?>>)?.firstOrNull {
            ((it["client_info"] as? Map<String, Any?>)?.get("android_client_info") as? Map<String, Any?>)?.get("package_name") == "com.ormo.customer"
        }
        val fileValues = mapOf(
            "appId" to ((gsClient?.get("client_info") as? Map<String, Any?>)?.get("mobilesdk_app_id") as? String),
            "apiKey" to (((gsClient?.get("api_key") as? List<Map<String, Any?>>)?.firstOrNull())?.get("current_key") as? String),
            "projectId" to (gsProject?.get("project_id") as? String),
            "senderId" to (gsProject?.get("project_number") as? String),
        )
        firebaseValues = fileValues
        fun fcm(name: String) = "\"${((project.findProperty("ormo.fcm.$name") as String?) ?: fileValues[name]).orEmpty()}\""
        buildConfigField("String", "FCM_APP_ID", fcm("appId"))
        buildConfigField("String", "FCM_API_KEY", fcm("apiKey"))
        buildConfigField("String", "FCM_PROJECT_ID", fcm("projectId"))
        buildConfigField("String", "FCM_SENDER_ID", fcm("senderId"))

        // ---- 오류 모니터링(Sentry) ----
        // DSN 은 저장소에 두지 않고 내 PC 의 ormo-keys.txt 에만 둔다:  ormo.sentry.dsn:https://...@...ingest.sentry.io/...
        // 값이 없으면 Sentry 는 아예 시작하지 않는다 (디버그·다른 PC 빌드는 아무것도 보내지 않는다).
        val sentryDsn = ormoKey("ormo.sentry.dsn").orEmpty()
        manifestPlaceholders["sentryDsn"] = sentryDsn
        buildConfigField("boolean", "SENTRY_ENABLED", sentryDsn.isNotEmpty().toString())
        manifestPlaceholders["sentryEnvironment"] = "debug"
    }

    // 릴리스 서명(Play 업로드 키). 비밀번호·키 파일은 저장소에 두지 않고 내 PC 의 ~/.gradle/gradle.properties 에만 둔다:
    //   ormo.storeFile=C:/dev/ormo-keys/ormo-upload.jks
    //   ormo.storePassword=...   ormo.keyAlias=ormo-upload   ormo.keyPassword=...
    // 값이 없으면 서명하지 않은 채로 빌드된다 (다른 PC·CI 에서도 빌드는 되도록).
    val uploadStoreFile = project.findProperty("ormo.storeFile") as String?
    signingConfigs {
        if (uploadStoreFile != null) {
            create("release") {
                storeFile = file(uploadStoreFile)
                storePassword = project.findProperty("ormo.storePassword") as String?
                keyAlias = project.findProperty("ormo.keyAlias") as String?
                keyPassword = project.findProperty("ormo.keyPassword") as String?
            }
        }
    }

    buildTypes {
        // ---- 분석(GA4·Clarity): 정책 승인 전이라 디버그 빌드에만 넣는다. 릴리스에는 SDK 자체가 없다 ----
        debug {
            // Google Analytics SDK 는 코드로 넘긴 설정이 아니라 문자열 리소스를 읽는다 (Google Services 플러그인 대신 직접 넣는다)
            mapOf(
                "google_app_id" to "appId",
                "google_api_key" to "apiKey",
                "gcm_defaultSenderId" to "senderId",
                "project_id" to "projectId",
            ).forEach { (resource, key) -> firebaseValues[key]?.let { resValue("string", resource, it) } }
            buildConfigField("String", "CLARITY_PROJECT_ID", "\"${ormoKey("ormo.clarity.projectId").orEmpty()}\"")
        }
        release {
            // 릴리스에는 가짜 서버를 쓰지 않는다. 주소는 운영 서버(https) 고정, 다른 서버로 빌드할 때만 -Pormo.apiBaseUrl 로 바꾼다.
            val prodUrl = (project.findProperty("ormo.apiBaseUrl") as String?) ?: "https://api.orso.it.kr/api/v1"
            require(prodUrl.startsWith("https://")) { "릴리스의 ormo.apiBaseUrl 은 https 여야 합니다: $prodUrl" }
            buildConfigField("boolean", "USE_FAKE_AUTH", "false")
            buildConfigField("boolean", "USE_FAKE_BACKEND", "false")
            buildConfigField("String", "API_BASE_URL", "\"$prodUrl\"")
            if (uploadStoreFile != null) signingConfig = signingConfigs.getByName("release")
            manifestPlaceholders["sentryEnvironment"] = "production"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true // 포트원 SDK 가 요구
    }
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))

    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    // Figma 모션(스플래시 로고·가입 축하·주문 완료·주문 만료)을 Lottie JSON 으로 재생
    implementation("com.airbnb.android:lottie-compose:6.6.7")
    // 결제창: 포트원 V2 안드로이드 SDK (github.com/portone-io/android-sdk)
    implementation("com.github.portone-io:android-sdk:0.2.3")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    // 푸시 알림: FCM 수신만 쓴다 (분석 등 다른 Firebase 기능은 넣지 않는다)
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")

    // 오류·성능 모니터링: 앱 오류·ANR, 앱 시작·화면 로딩 성능을 보낸다 (화면 녹화·스크린샷은 쓰지 않는다). 설정은 AndroidManifest.xml
    implementation("io.sentry:sentry-android:8.68.0")

    // 분석: 디버그 빌드 전용 (src/debug, 릴리스는 src/release 의 아무것도 하지 않는 구현)
    debugImplementation("com.google.firebase:firebase-analytics")
    debugImplementation("com.microsoft.clarity:clarity:3.11.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

// ---- Sentry Gradle 플러그인: 릴리스 R8 매핑을 올려 오류의 스택 트레이스를 읽을 수 있게 한다 ----
// 인증 토큰은 ormo-keys.txt 의 ormo.sentry.authToken 또는 환경변수 SENTRY_AUTH_TOKEN (저장소에 두지 않는다).
// org/project 는 ormo.sentry.org / ormo.sentry.project. 토큰이 없으면 업로드만 건너뛰고 빌드는 그대로 된다.
val sentryAuthToken = ormoKey("ormo.sentry.authToken") ?: System.getenv("SENTRY_AUTH_TOKEN")
sentry {
    org.set(ormoKey("ormo.sentry.org"))
    projectName.set(ormoKey("ormo.sentry.project"))
    authToken.set(sentryAuthToken)
    includeProguardMapping.set(true)
    autoUploadProguardMapping.set(!sentryAuthToken.isNullOrBlank())
    // 성능 추적용 자동 계측(OkHttp·Compose·DB·파일)과 SDK 자동 설치는 쓰지 않는다
    tracingInstrumentation { enabled.set(false) }
    autoInstallation { enabled.set(false) }
    includeDependenciesReport.set(false)
    telemetry.set(false)
}
