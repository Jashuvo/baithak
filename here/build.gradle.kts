import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * The whole app on an ordinary computer, with no Android SDK: compiled against Android's own classes as Robolectric
 * publishes them on Maven Central, run and drawn by Robolectric, and packed by tools/apk.sh.
 * OUT (default build/here) is where tools/res.sh put the resources.
 */
plugins { kotlin("jvm") }

val out = file(providers.environmentVariable("OUT").orElse(rootProject.file("build/here").path).get())
// Engines and models for the tests that speak and listen; see "Tests" in docs/INSIDE.md. Those tests are left out where they are missing.
val native = System.getenv("BAITHAK_NATIVE") ?: rootProject.file("local/native").path
val androidLib: Configuration by configurations.creating
val androidRun: Configuration by configurations.creating
val conscrypt: Configuration by configurations.creating

kotlin {
    jvmToolchain(21)
    // dx knows nothing of lambdas made by the virtual machine, so the compiler writes them out as classes.
    compilerOptions { jvmTarget.set(JvmTarget.JVM_1_8); freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline", "-Xno-call-assertions", "-Xno-param-assertions", "-Xno-receiver-assertions", "-jvm-default=enable", "-Xsuppress-deprecated-jvm-target-warning") }
}
java { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }

val conscryptClasses = tasks.register<Copy>("conscryptClasses") { from({ conscrypt.map { zipTree(it) } }) { include("classes.jar", "jni/arm64-v8a/*") }; into(layout.buildDirectory.dir("conscrypt")) }

sourceSets {
    main { java.srcDir(File(out, "gen")); kotlin.srcDirs(rootProject.file("app/src/main/kotlin"), rootProject.file("core/src/main/kotlin")) }
    test { kotlin.srcDir(rootProject.file("app/src/test/kotlin")); kotlin.srcDir(rootProject.file("core/src/test/kotlin/com/jubayed/baithak/core/adb").let { d -> fileTree(d) { include("PlayedPhone.kt") }.dir }); kotlin.exclude("**/AdbTest.kt"); java.srcDir("src/stand-in") }
}

dependencies {
    androidLib("org.robolectric:android-all:16-robolectric-13921718-2") { isTransitive = false }
    androidRun("org.robolectric:android-all-instrumented:16-robolectric-13921718-2-i7") { isTransitive = false }
    conscrypt("org.conscrypt:conscrypt-android:2.10.0@aar")
    compileOnly(files(androidLib))
    implementation(files(rootProject.file("app/libs/sherpa-onnx-classes.jar"), rootProject.file("app/libs/onnxruntime-classes.jar")))
    implementation(files(layout.buildDirectory.file("conscrypt/classes.jar")).builtBy(conscryptClasses))
    // Everything the tests run on is fetched beforehand by tools/setup.sh.
    testImplementation(fileTree(File(out, "tlibs")) { include("*.jar"); exclude("kotlin-stdlib*", "conscrypt-openjdk*", "annotations-13*") })
    testImplementation("org.conscrypt:conscrypt-openjdk-uber:2.10.0")
    testCompileOnly(files(androidLib)); testRuntimeOnly(files(androidLib))
}

tasks.named<JavaCompile>("compileTestJava") { options.compilerArgs.add("-nowarn") }
val config = layout.buildDirectory.dir("robolectric")
// Robolectric finds the app the way Android Studio would show it. tools/opens.sh stands on this too.
val ready = tasks.register("ready") {
    val run = androidRun; inputs.files(run); val apk = File(out, "res.apk"); val manifest = File(out, "AndroidManifest.xml"); val assets = rootProject.file("app/src/main/assets"); val home = config; dependsOn("testClasses")
    doLast {
        val d = home.get().asFile; File(d, "com/android/tools").mkdirs()
        File(d, "com/android/tools/test_config.properties").writeText("android_custom_package=com.jubayed.baithak\nandroid_merged_manifest=$manifest\nandroid_merged_assets=$assets\nandroid_resource_apk=$apk\n")
        File(d, "deps").mkdirs(); run.forEach { f -> val t = File(d, "deps/" + f.name); if (!t.exists()) f.copyTo(t) }
    }
}
tasks.test {
    useJUnit(); dependsOn(ready)
    // Conscrypt as built for a computer; the app's own copy looks for the Android library.
    classpath = classpath.filter { !it.path.endsWith("conscrypt/classes.jar") } + files(config)
    systemProperty("robolectric.offline", "true"); systemProperty("robolectric.dependency.dir", File(config.get().asFile, "deps").path); systemProperty("robolectric.graphicsMode", "NATIVE"); systemProperty("robolectric.enabledSdks", "36"); systemProperty("robolectric.pixelCopyRenderMode", "hardware")
    systemProperty("shots", File(out, "shots").path); systemProperty("java.library.path", "$native/sherpa-onnx/native/linux-x64")
    systemProperty("onnxruntime.native.path", "$native/ort"); systemProperty("baithak.root", rootProject.projectDir.path); System.getProperties().filterKeys { it.toString().startsWith("baithak.") }.forEach { (k, v) -> systemProperty(k.toString(), v) }
    maxHeapSize = "3g"; jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.nio=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED", "--add-opens=java.base/java.net=ALL-UNNAMED", "--add-opens=java.base/java.io=ALL-UNNAMED")
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = providers.gradleProperty("say").isPresent }
}
