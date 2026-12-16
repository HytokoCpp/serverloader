plugins {
    application
    java
}

group = "io.serverloader"
version = "0.3.0"

base {
    archivesName.set("serverloader")
}

val gitCommit: String = try {
    providers.exec {
        commandLine("git", "rev-parse", "--short", "HEAD")
    }.standardOutput.asText.get().trim()
} catch (e: Exception) {
    "unknown"
}
val releaseChannel: String = if (System.getenv("SERVERLOADER_RELEASE") == "true") "release" else "dev"

repositories {
    mavenCentral()
}

val picocliVersion = "4.7.7"
val gsonVersion = "2.15.0"
val commonsCompressVersion = "1.28.0"
val jlineVersion = "3.30.17"
val snakeYamlVersion = "2.7"
val tomljVersion = "1.1.1"
val junitVersion = "6.1.3"

dependencies {
    implementation("info.picocli:picocli:$picocliVersion")
    implementation("com.google.code.gson:gson:$gsonVersion")
    implementation("org.apache.commons:commons-compress:$commonsCompressVersion")
    implementation("org.jline:jline:$jlineVersion")
    implementation("org.yaml:snakeyaml:$snakeYamlVersion")
    implementation("org.tomlj:tomlj:$tomljVersion")

    testImplementation(platform("org.junit:junit-bom:$junitVersion"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:all,-serial,-processing")
}

application {
    mainClass = "io.serverloader.cli.ServerLoaderCli"
    applicationName = "serverloader"
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}

// Стандартные скрипты Gradle не нужны: у нас свои лаунчеры, которые ищут Java в javas/.
tasks.startScripts {
    enabled = false
}

distributions {
    main {
        contents {
            from("scripts/serverloader.sh") {
                into("bin")
                filePermissions { unix("rwxr-xr-x") }
            }
            from("scripts/serverloader.sh") {
                into("bin")
                rename { "serverloader" }
                filePermissions { unix("rwxr-xr-x") }
            }
            from("scripts/serverloader.bat") {
                into("bin")
            }
        }
    }
}

tasks.processResources {
    inputs.property("version", version.toString())
    inputs.property("commit", gitCommit)
    inputs.property("channel", releaseChannel)
    filesMatching("build-info.properties") {
        expand(
            "version" to version.toString(),
            "commit" to gitCommit,
            "channel" to releaseChannel,
        )
    }
}

val fatJar by tasks.registering(Jar::class) {
    group = "build"
    description = "Собирает один исполняемый jar со всеми зависимостями"
    archiveClassifier.set("all")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "io.serverloader.cli.ServerLoaderCli"
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

tasks.register<JavaExec>("smokeLog") {
    group = "verification"
    description = "Печатает версию собранного приложения"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "io.serverloader.cli.ServerLoaderCli"
    args("--version")
}
