import java.util.Properties

plugins {
	alias(libs.plugins.android.application)
	alias(libs.plugins.compose.compiler)
}

// Release signing key lives outside the repo: ~/.config/d878-cfw/release.properties
// (storeFile, storePassword, keyAlias, keyPassword). Without it, release builds are unsigned.
val signingProps = Properties().apply {
	val f = File(System.getProperty("user.home"), ".config/d878-cfw/release.properties")
	if (f.exists()) f.inputStream().use { load(it) }
}

android {
	namespace = "com.ni7o.d878"
	compileSdk = 37

	defaultConfig {
		applicationId = "com.ni7o.d878"
		minSdk = 33   // BLE APIs used (writeCharacteristic(c, bytes, type) etc.) are Android 13+
		targetSdk = 37
		versionCode = 6
		versionName = "1.5"
	}

	signingConfigs {
		if (signingProps.getProperty("storeFile") != null) {
			create("release") {
				storeFile = File(signingProps.getProperty("storeFile"))
				storePassword = signingProps.getProperty("storePassword")
				keyAlias = signingProps.getProperty("keyAlias")
				keyPassword = signingProps.getProperty("keyPassword")
			}
		}
	}

	buildTypes {
		release {
			isMinifyEnabled = true
			isShrinkResources = true
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
			signingConfigs.findByName("release")?.let { signingConfig = it }
		}
	}

	buildFeatures {
		compose = true
	}

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_21
		targetCompatibility = JavaVersion.VERSION_21
	}
}

dependencies {
	testImplementation("junit:junit:4.13.2")
	implementation(platform(libs.androidx.compose.bom))
	implementation(libs.androidx.compose.material3)
	implementation(libs.androidx.compose.ui)
	implementation(libs.androidx.compose.icons)
	implementation(libs.osmdroid)
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.lifecycle.viewmodel.compose)
}
