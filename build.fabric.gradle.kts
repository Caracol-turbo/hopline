plugins {
    // Applies the right Loom variant for the Minecraft version
    id("dev.kikugie.loom-back-compat")
    kotlin("jvm")
    `maven-publish`
    id("me.modmuss50.mod-publish-plugin")
}

// DO NOT set group = ...!
version = sc.properties["mod.version"]
base.archivesName = "${sc.properties["mod.id"]}-fabric-${sc.current.version}"

val requiredJava: JavaVersion = when {
    sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
    sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
    else -> JavaVersion.VERSION_17
}

// The other loader's entrypoints don't compile here.
sourceSets.main {
    java.exclude("dev/hopline/neoforge/**")
    java.exclude("dev/hopline/forge/**")
}

dependencies {
    minecraft("com.mojang:minecraft:${sc.current.version}")
    // Applies Mojang Mappings on obfuscated versions
    loomx.applyMojangMappings()

    // Use `mod{dependency type}` even on 26.1+: loom-back-compat converts them
    modImplementation("net.fabricmc:fabric-loader:${sc.properties["deps.fabric_loader"]}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${sc.properties["deps.fabric_api"]}")
    modImplementation("net.fabricmc:fabric-language-kotlin:${sc.properties["deps.flk"]}")


    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
    testImplementation(libs.kotlin.test.junit5)
}

loom {
    fabricModJsonPath = rootProject.file("src/main/resources/fabric.mod.json")
    mixin {
        defaultRefmapName = "${sc.properties["mod.id"]}.refmap.json"
    }
    runConfigs.all {
        preferGradleTask = true
        runDirectory = rootProject.file("run")
    }
}

java {
    withSourcesJar()
    targetCompatibility = requiredJava
    sourceCompatibility = requiredJava
    toolchain {
        languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
    }
}

kotlin {
    jvmToolchain(requiredJava.majorVersion.toInt())
}

tasks {
    test {
        useJUnitPlatform()
        // Unit tests never reach the public relays; RelayLiveTest builds its clients itself and
        // only runs with HOPLINE_LIVE_RELAY=1.
        systemProperty("hopline.relays", "off")
    }

    processResources {
        // Minecraft's pack format differs per version; pack.mcmeta gets this JSON fragment (see stonecutter.properties.toml).
        fun packTuple(value: String): List<Int> = value.split('.').map(String::toInt)
        fun packCompare(a: List<Int>, b: List<Int>): Int {
            for (i in 0 until maxOf(a.size, b.size)) {
                val diff = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
                if (diff != 0) return diff
            }
            return 0
        }
        val packResource = sc.properties["mod.pack_resource"].toString()
        val packResourceTuple = packTuple(packResource)
        val packDataTuple = packTuple(sc.properties["mod.pack_data"].toString())
        val (packLower, packUpper) = if (packCompare(packResourceTuple, packDataTuple) <= 0) packResourceTuple to packDataTuple
            else packDataTuple to packResourceTuple
        val packFields = if (sc.current.parsed >= "1.21.9") {
            "\"min_format\": [${packLower.joinToString(", ")}], \"max_format\": [${packUpper.joinToString(", ")}]"
        } else {
            "\"pack_format\": $packResource, \"supported_formats\": [${packLower.joinToString(", ")}, ${packUpper.joinToString(", ")}]"
        }
        val props = mapOf(
            "mod_id" to sc.properties["mod.id"],
            "mod_name" to sc.properties["mod.name"],
            "version" to sc.properties["mod.version"],
            "description" to sc.properties["mod.description"],
            "mod_author" to sc.properties["mod.author"],
            "license" to sc.properties["mod.license"],
            "minecraft_version" to sc.properties["mod.mc_compat"],
            "java_version" to requiredJava.majorVersion,
            "mixin_java" to "JAVA_${requiredJava.majorVersion}",
            "pack_fields" to packFields,
        )
        inputs.properties(props)
        filesMatching(listOf("fabric.mod.json", "*.mixins.json", "pack.mcmeta")) { expand(props) }
        exclude("META-INF/neoforge.mods.toml", "hopline.neoforge.mixins.json", "META-INF/mods.toml", "hopline.forge.mixins.json")
    }

    withType<Jar> {
        from(rootProject.file("LICENSE")) { rename { "${it}_Hopline" } }
    }

    register<Copy>("buildAndCollect") {
        group = "build"
        description = "Builds the mod jar and copies it to build/libs/{mod version}/"
        from(loomx.modJar.flatMap { it.archiveFile })
        into(rootProject.layout.buildDirectory.dir("libs/${sc.properties["mod.version"]}"))
    }
}

// Publishing to Modrinth and CurseForge: `./gradlew publishMods` (tokens come from the environment).
publishMods {
    file = loomx.modJar.flatMap { it.archiveFile }
    displayName = "Hopline ${sc.properties["mod.version"]} (Fabric ${sc.current.version})"
    version = "${sc.properties["mod.version"]}+${sc.current.version}-fabric"
    changelog = providers.environmentVariable("CHANGELOG").orElse("See https://github.com/Gnevoo/hopline/releases")
    type = STABLE
    modLoaders.add("fabric")
    dryRun = providers.environmentVariable("MODRINTH_TOKEN").orNull == null ||
        sc.properties["publish.modrinth"].isBlank()

    val mcReleases = sc.properties.rawOrNull("mod", "mc_releases")?.asList().orEmpty().map { it.toString() }

    modrinth {
        accessToken = providers.environmentVariable("MODRINTH_TOKEN")
        projectId = sc.properties["publish.modrinth"]
        minecraftVersions.addAll(mcReleases)
        requires("fabric-api", "fabric-language-kotlin")
    }
    curseforge {
        accessToken = providers.environmentVariable("CURSEFORGE_TOKEN")
        projectId = sc.properties["publish.curseforge"]
        minecraftVersions.addAll(mcReleases)
        javaVersions.add(requiredJava)
        clientRequired = true
        serverRequired = false
        requires("fabric-api", "fabric-language-kotlin")
    }
}

// Maven artifacts, one per Minecraft version and loader: dev.hopline:hopline-fabric-<mc>:<version>.
// Mods built on Hopline compile against them (jar-in-jar). `./gradlew publishToMavenLocal` for local development;
// `./gradlew publish` also writes a file repository to build/repo (the root build directory).
publishing {
    publications {
        register<MavenPublication>("mod") {
            groupId = sc.properties["mod.group"]
            artifactId = base.archivesName.get()
            version = sc.properties["mod.version"]
            from(components["java"])
        }
    }
    repositories {
        maven(rootProject.layout.buildDirectory.dir("repo")) { name = "buildRepo" }
    }
}
