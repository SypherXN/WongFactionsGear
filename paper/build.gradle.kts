plugins {
    `paper-plugin`
}

project.group = "${rootProject.group}.paper"

val sim = sourceSets.create("sim") {
    // Standard src/sim/java layout and the project Java 25 toolchain.
    // Share main classes/resources in one direction only: jar and shadowJar still use main.
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

tasks.register<JavaExec>("simulate") {
    group = "application"
    description = "Run the standalone combat simulator."
    classpath = sim.runtimeClasspath
    mainClass.set("dev.sypherxn.customenchantments.sim.SimMain")
    // Repository examples are passed as paper/sim-examples/... from the root.
    workingDir = rootProject.projectDir
}

// Long-running study probes live outside src/test so :paper:test stays fast; run with :paper:probe.
val probes = sourceSets.create("probes") {
    compileClasspath += sourceSets.main.get().output + sim.output
    runtimeClasspath += sourceSets.main.get().output + sim.output
}

repositories {
    exclusiveContent {
        forRepository {
            maven("https://repo.essentialsx.net/releases")
        }

        filter {
            includeGroup("net.essentialsx")
        }
    }

    maven("https://repo.md-5.net/content/repositories/snapshots/")

    maven("https://ci.ender.zone/plugin/repository/everything/")

    maven("https://repo.glaremasters.me/repository/towny/")

    maven("https://repo.bg-software.com/repository/api/")

    maven("https://repo.incredibleplugins.com/releases/")

    maven("https://repo.triumphteam.dev/snapshots/")

    maven("https://maven.enginehub.org/repo/")

    // EconomyShopGUI-API is only published through JitPack.
    maven("https://jitpack.io") {
        content { includeGroup("com.github.Gypopo") }
    }
}

dependencies {
    implementation(libs.triumph.cmds)
    implementation(libs.fusion.paper)

    implementation(libs.metrics)

    compileOnly(libs.vault) {
        exclude("org.bukkit", "bukkit")
    }

    compileOnly(libs.bundles.protection)
    // SaberFactions ships its own Factions API; pinned local jar, not a Maven dependency.
    compileOnly(files(rootProject.file("libs/SaberFactions.jar")))
    compileOnly(libs.bundles.skyblock)
    compileOnly(libs.bundles.parties)
    compileOnly(libs.bundles.vanish)
    compileOnly(libs.bundles.claims)
    compileOnly(libs.bundles.plot)

    compileOnly(libs.bundles.shared)
    compileOnly(libs.wildstacker)
    // FORK: EconomyShopGUI pricing for Auto Sell; jitpack.io/Gypopo/EconomyShopGUI-API.
    compileOnly(libs.economyshopgui)

    // Paper API supplies headless YamlConfiguration and SnakeYAML; no server runtime.
    add(sim.implementationConfigurationName, "io.papermc.paper:paper-api:${libs.versions.paper.get()}")
    testImplementation(sim.output)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    add(probes.implementationConfigurationName, "io.papermc.paper:paper-api:${libs.versions.paper.get()}")
    add(probes.implementationConfigurationName, sim.output)
    add(probes.implementationConfigurationName, libs.junit.jupiter)
    add(probes.runtimeOnlyConfigurationName, libs.junit.platform.launcher)
}

tasks {
    build {
        dependsOn(shadowJar)
    }

    shadowJar {
        listOf(
            "com.ryderbelserion.fusion",
            "dev.triumphteam",
            "org.bstats"
        ).forEach {
            relocate(it, "libs.$it")
        }
    }

    configurations.all { //todo() FIX ME later, fucking forced dependencies, give me a fucking break
        resolutionStrategy {
            force("org.apache.logging.log4j:log4j-bom:2.24.1")
            force("com.google.guava:guava:33.3.1-jre")
            force("com.google.code.gson:gson:2.11.0")
            force("it.unimi.dsi:fastutil:8.5.15")
        }
    }

    test {
        useJUnitPlatform()
    }

    register<Test>("probe") {
        group = "verification"
        description = "Run the long-running sim study probes."
        useJUnitPlatform()
        testClassesDirs = probes.output.classesDirs
        classpath = probes.runtimeClasspath
    }

    runServer {
        jvmArgs("-Dnet.kyori.ansi.colorLevel=truecolor")
        jvmArgs("-Dcom.mojang.eula.agree=true")

        downloadPlugins {
            modrinth("luckperms", "v5.5.0-bukkit")
        }

        defaultCharacterEncoding = Charsets.UTF_8.name()

        minecraftVersion(libs.versions.minecraft.get())
    }
}
