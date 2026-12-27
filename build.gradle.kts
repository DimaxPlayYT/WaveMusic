plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

val signingRuntime by configurations.creating
dependencies {
    signingRuntime("com.android.tools.build:apksig:8.7.3")
}
tasks.register<Copy>("packageSigner") {
    from(signingRuntime) { into("lib") }
    from("signer")
    into(layout.buildDirectory.dir("wave-sign"))
}
