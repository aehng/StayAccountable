plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    testImplementation(libs.junit)
}

tasks.test {
    systemProperty("spec.dir", rootProject.file("spec").absolutePath)
    inputs.dir(rootProject.file("spec"))
}
