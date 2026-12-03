import java.security.MessageDigest
plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
android {
 namespace = "edu.interview"
 compileSdk = 35
 defaultConfig { applicationId = "edu.interview"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "0.1.0" }
 buildFeatures { compose = true }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies {
 testImplementation("junit:junit:4.13.2")
 implementation("androidx.camera:camera-camera2:1.4.1")
 implementation("androidx.camera:camera-lifecycle:1.4.1")
 implementation("androidx.camera:camera-view:1.4.1")
 implementation("com.google.mediapipe:tasks-vision:0.10.21")
 implementation("com.bihe0832.android:lib-sherpa-onnx:8.6.10")
 implementation("com.squareup.okhttp3:okhttp:4.12.0")

 implementation(platform("androidx.compose:compose-bom:2024.12.01"))
 implementation("androidx.activity:activity-compose:1.9.3")
 implementation("androidx.compose.material3:material3")
 implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
 implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
}

val verifyFaceModel by tasks.registering {
 val model = layout.projectDirectory.file("src/main/assets/face_landmarker.task")
 inputs.file(model)
 doLast {
  val hash=MessageDigest.getInstance("SHA-256").digest(model.asFile.readBytes()).joinToString("") { "%02x".format(it) }
  check(hash=="64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff") { "Official face model checksum mismatch" }
 }
}
tasks.named("preBuild") { dependsOn(verifyFaceModel) }
