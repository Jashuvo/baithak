plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    // ONNX Runtime's Java classes (MIT, 1.28.0) for the model that tells voices apart; its native part is the speech engine's own.
    // The speech engine's Kotlin classes (Apache-2.0, k2-fsa/sherpa-onnx 2.0.4). The app brings them again with their native part.
    compileOnly(files("libs/sherpa-onnx-classes.jar", "libs/onnxruntime-classes.jar"))
    testImplementation(files("libs/sherpa-onnx-classes.jar", "libs/onnxruntime-classes.jar"))
    testImplementation(kotlin("test"))
    testImplementation("org.conscrypt:conscrypt-openjdk-uber:2.10.0")
}

val native = System.getenv("BAITHAK_NATIVE") ?: rootProject.file("local/native").path
tasks.test {
    useJUnitPlatform()
    testLogging { events("failed"); showStandardStreams = providers.gradleProperty("say").isPresent; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
    // The native part of ONNX Runtime, for the test that runs a small model before and after it is packed. Without it that test is left out.
    val ort = File("$native/ort"); if (ort.isDirectory) { systemProperty("onnxruntime.native.path", ort.path); environment("LD_LIBRARY_PATH", ort.path) }
    System.getProperties().filterKeys { it.toString().startsWith("baithak.") }.forEach { (k, v) -> systemProperty(k.toString(), v) }
}

// gradle :core:show -PcoreOnly prints the notes made from the written test meetings.
tasks.register<JavaExec>("show") {
    classpath = sourceSets["test"].runtimeClasspath
    jvmArgs("-Donnxruntime.native.path=$native/ort", "-Djava.library.path=$native/sherpa-onnx/native/linux-x64")
    environment("LD_LIBRARY_PATH", "$native/ort")
    mainClass = providers.gradleProperty("main").orElse("com.jubayed.baithak.core.EngineShowKt")
    providers.gradleProperty("args").orNull?.let { args(it.split(',')) }
}

// gradle :core:icuTest -PcoreOnly runs the tests once more on ICU, which Android's own java.util.regex stands on. tools/icu/run.sh says why.
val asm = configurations.create("asm"); dependencies { "asm"("org.ow2.asm:asm-commons:9.11.1") }
tasks.register<Exec>("icuTest") {
    group = "verification"; dependsOn("testClasses"); workingDir = rootDir
    if (File("$native/ort").isDirectory) { environment("LD_LIBRARY_PATH", "$native/ort:$native/sherpa-onnx/native/linux-x64"); environment("BAITHAK_JAVA", "-Donnxruntime.native.path=$native/ort -Djava.library.path=$native/sherpa-onnx/native/linux-x64") }
    val sets = project.extensions.getByType<SourceSetContainer>()
    commandLine("tools/icu/run.sh", asm.asPath, sets["main"].output.asPath, sets["test"].output.asPath, sets["test"].runtimeClasspath.asPath)
}
