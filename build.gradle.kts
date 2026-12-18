import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.intellijPlatform)
    alias(libs.plugins.intellijPlatform.grammarkit)
}

group = "com.jsoizo"
version = "0.1.0"

// Optional: CI and other machines may have no local IDE, so the tasks that use it exist only when it does.
val localIde = file(providers.gradleProperty("localIdePath").getOrElse("/Applications/IntelliJ IDEA.app"))
    .takeIf { it.exists() }
val runIdeLocalName = "runIdeLocal"

val compileTargetBranchAndBuild = provider {
    val (branch, build) = intellijPlatform.productInfo.buildNumber.split('.')
    "$branch.$build"
}

dependencyLocking {
    lockAllConfigurations()
}

// The local IDE differs per machine, so its build number must not end up in the lock state.
configurations.matching { it.name.endsWith("_$runIdeLocalName") || it.name.endsWith("LocalInstance") }.configureEach {
    resolutionStrategy.deactivateDependencyLocking()
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        intellijIdea(libs.versions.lowestSupportedIntellijIdea)
        testFramework(TestFrameworkType.Platform)
        pluginVerifier()
    }
    testImplementation(libs.junit4)
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
        languageVersion = KotlinVersion.KOTLIN_2_2
        apiVersion = KotlinVersion.KOTLIN_2_2
    }
}

tasks.generateLexer {
    sourceFile = file("src/main/grammars/Dafny.flex")
}

sourceSets.main {
    java.srcDir(tasks.generateLexer)
}

tasks.jar {
    from("LICENSE") {
        into("META-INF")
    }
}

providers.gradleProperty("unsignedPluginArchive").orNull?.let { archive ->
    tasks.signPlugin {
        archiveFile.set(layout.projectDirectory.file(archive))
    }
}

tasks.verifyPluginSignature {
    inputArchiveFile.set(tasks.signPlugin.flatMap { it.signedArchiveFile })
}

tasks.publishPlugin {
    dependsOn(tasks.verifyPluginSignature)
    archiveFiles.setFrom(tasks.verifyPluginSignature.flatMap { it.inputArchiveFile })
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = compileTargetBranchAndBuild
            untilBuild = provider { null }
        }
    }
    pluginVerification {
        ides {
            create(IntelliJPlatformType.IntellijIdea, libs.versions.lowestSupportedIntellijIdea)
            localIde?.let { local(it) }
        }
    }
}

if (localIde != null) {
    intellijPlatformTesting {
        runIde {
            register(runIdeLocalName) {
                localPath = localIde
            }
        }
    }
}
