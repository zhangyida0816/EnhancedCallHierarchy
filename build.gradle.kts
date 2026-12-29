import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.2.1"
}
group = "local.callhierarchy"
version = "1.0.5"
java { toolchain.languageVersion.set(JavaLanguageVersion.of(21)) }
repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}
val sdk = providers.gradleProperty("ideaHome").orElse(file(".sdk/idea").absolutePath).get()
dependencies {
    intellijPlatform {
        if (file(sdk).isDirectory) local(sdk)
        else intellijIdeaCommunity("2024.2.1", useInstaller = false)
        bundledPlugin("com.intellij.java")
        if (!file(sdk).isDirectory) {
            testFramework(TestFrameworkType.Platform)
            testFramework(TestFrameworkType.Plugin.Java)
        }
        pluginVerifier("1.384")
    }
    if (file(sdk).isDirectory) testImplementation(files("$sdk/lib/testFramework.jar"))
    testImplementation("org.opentest4j:opentest4j:1.3.0")
    testImplementation("junit:junit:4.13.2")
}
intellijPlatform {
    instrumentCode.set(false)
    buildSearchableOptions.set(false)
    pluginConfiguration {
        ideaVersion {
            sinceBuild.set("242")
            untilBuild.set("263.*")
        }
    }
    pluginVerification {
        ides { if (file(sdk).isDirectory) local(sdk) else ide("IC-2024.2.1") }
    }
}
tasks.jar { from(listOf("LICENSE", "NOTICE.txt", "THIRD_PARTY_NOTICES.md")) { into("META-INF") } }
tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }
tasks.test {
    maxHeapSize = "2g"
    testLogging { events("passed", "skipped", "failed"); showStandardStreams = true }
}


tasks.runIde {
    providers.gradleProperty("demoPath").orNull?.let { args(it) }
}
