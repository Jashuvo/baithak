// What the build without the Android SDK stands on, all from Maven Central: gradle -p tools/fetch get -Pto=folder (tools/setup.sh does it).
plugins { `java-library` }
val tests: Configuration by configurations.creating { attributes { attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME)); attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM)); attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY)) } }
val android: Configuration by configurations.creating
val packing: Configuration by configurations.creating
dependencies {
    // Robolectric without the parts from Google's own server; here/src/stand-in has the little it asks of them.
    tests("org.robolectric:robolectric:4.18.1") { listOf("androidx.test", "androidx.test.espresso", "androidx.test.services", "androidx.annotation", "androidx.tracing", "androidx.lifecycle", "androidx.concurrent").forEach { g -> exclude(group = g) } }
    tests("junit:junit:4.13.2")
    tests("org.jetbrains.kotlin:kotlin-test-junit:2.4.21")
    android("org.robolectric:android-all:16-robolectric-13921718-2") { isTransitive = false }
    // tools/apk.sh finds these in Gradle's own store.
    packing("com.guardsquare:proguard-base:7.10.0"); packing("org.ow2.asm:asm-tree:9.11.1")
}
val to = providers.gradleProperty("to").orElse("../../build/here")
tasks.register<Copy>("get") { into(to); into("tlibs") { from(tests) }; from(android) { rename { "android.jar" } }; doLast { packing.files.size } }
