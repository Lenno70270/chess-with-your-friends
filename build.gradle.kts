plugins {
    id("net.fabricmc.fabric-loom") version "1.18.2"
}

val mcVersion = property("minecraft_version").toString()
version = "${property("mod_version")}+mc$mcVersion"
group = property("maven_group").toString()

base {
    archivesName.set(property("archives_base_name").toString())
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
}

dependencies {
    "minecraft"("com.mojang:minecraft:$mcVersion")
    implementation("net.fabricmc:fabric-loader:${property("fabric_loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

// Automated in-game test: drives the real client against a local relay and saves screenshots.
fabricApi {
    configureTests {
        createSourceSet.set(true)
        modId.set("chesswyf-gametest")
        enableGameTests.set(false)
        enableClientGameTests.set(true)
        eula.set(true)
        clearRunDirectory.set(true)
    }
}

tasks.processResources {
    val props = mapOf("version" to version.toString())
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// The game test talks to a relay started locally with --no-auth (see relay/README.md).
tasks.matching { it.name == "runClientGameTest" }.configureEach {
    (this as JavaExec).systemProperty("chesswyf.relay", "ws://127.0.0.1:18099/ws")
    // ./gradlew runClientGameTest -Plang=en for English screenshots (default: German).
    systemProperty("chesswyf.testlang", (project.findProperty("lang") ?: "de").toString())
}
