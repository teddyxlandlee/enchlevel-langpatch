import com.google.common.hash.HashCode
import com.google.common.hash.Hashing
import me.modmuss50.mpp.ReleaseType
import org.objectweb.asm.ClassReader
import org.objectweb.asm.FieldVisitor
import xland.gradle.fiij.v4.TargetEnvironmentSpec
import java.io.DataOutputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.io.encoding.Base64
import kotlin.io.path.createParentDirectories
import kotlin.io.path.outputStream

buildscript {
    dependencies {
        classpath("com.google.guava:guava:33.8.0-jre")
    }
}

plugins {
    `java-library`
    idea
    id("me.modmuss50.mod-publish-plugin") version "2.2.1"
    id("xland.gradle.forge-init-injector") version "4.0.0"
    `maven-publish`
}

base {
    archivesName.set(project.ext["archives_base_name"].toString())
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

group = project.ext["maven_group"]!!
version = project.ext["mod_version"]!!

allprojects {
    repositories {
        mavenCentral()
        maven("https://maven.fabricmc.net") {
            name = "Fabric"
        }
        maven("https://libraries.minecraft.net") {
            name = "Mojang"
        }
        maven("https://maven.hixland.com") {
            name = "7c7maven"
        }
        maven("https://maven.neoforged.net/releases") {
            name = "NeoForged"
        }
        maven("https://maven.minecraftforge.net") {
            name = "MinecraftForge"
            content {
                includeGroup("net.minecraftforge")
            }
        }
    }
}

// Technically, modifications of LangPatch should apply to 1.7.10 as well.
// However, due to dependency issues (requiring ancient Guava, Log4j, ASM and FML support),
// we decide to support versions not lower than 1.12.2, whereas attempts on lower versions are
// not forbidden.
dependencies {
    implementation("net.fabricmc:fabric-loader:${project.ext["loader_version"]}")
    @Suppress("VulnerableLibraries")
    compileOnlyApi("com.google.guava:guava:21.0")
    @Suppress("VulnerableLibraries")
    implementation("com.google.code.gson:gson:2.8.0")   // used by MCF 1.12.2~1.17.1
    implementation("it.unimi.dsi:fastutil:8.2.1")
    implementation("org.apache.logging.log4j:log4j-api:2.8.1")

    implementation("net.fabricmc:sponge-mixin:0.11.4+mixin.0.8.5") {
        isTransitive = false
    }

    // Used by MCF 1.12.2 (actually 5.2; source compiled under 6.2 works; 5.2 targets JDK 1.3
    // where templates are unsupported)
    @Suppress("VulnerableLibraries")
    implementation("org.ow2.asm:asm:6.2")
    implementation("org.ow2.asm:asm-tree:6.2")
    @Suppress("VulnerableLibraries")
    implementation("org.ow2.asm:asm-commons:6.2")

    compileOnlyApi("org.apiguardian:apiguardian-api:1.1.2")
    compileOnlyApi("org.jetbrains:annotations:26.1.0")
    compileOnlyApi("org.jspecify:jspecify:1.0.1")
    compileOnly("com.google.errorprone:error_prone_annotations:2.49.0")
    runtimeOnly("org.apache.logging.log4j:log4j-core:2.26.1")
    runtimeOnly("com.google.guava:guava:33.8.0-jre")
    runtimeOnly("com.google.code.gson:gson:2.15.0")

    compileOnly("net.minecraftforge:forge:1.12.2-14.23.5.2864:universal") {
        isTransitive = false
    }
    compileOnly("net.minecraft:launchwrapper:1.12") {
        isTransitive = false
    }

    testImplementation(platform("org.junit:junit-bom:5.14.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

forgeInitInjector {
    modId = "enchlevellangpatch"
    stubPackage = "I_CDNx2L8vzK6E5HtDsRJ"
    clientEntrypoint("xland/mcmod/enchlevellangpatch/impl/LangPatchImpl")
    targetEnvironments(TargetEnvironmentSpec.forge113..TargetEnvironmentSpec.forgeLatest)
    targetEnvironments(TargetEnvironmentSpec.allNeo())
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching(listOf("fabric.mod.json", "META-INF/mods.toml", "META-INF/neoforge.mods.toml")) {
        expand("version" to project.version)
    }
}

tasks {
    val expectedHash = "3c09cc78904fc47fd583b680ecfa9e2ad7370787ea149d843a56fb8f8c15c8d4"

    processResources {
        @Suppress("UnstableApiUsage")
        val valueTable = destinationDirectory.file("xland/mcmod/enchlevellangpatch/impl/ValueTable.txt")
        doLast {
            // Compile-time check ValueTable.txt SHA-256 sum
            val expected: HashCode = HashCode.fromString(expectedHash)
            @Suppress("UnstableApiUsage")
            val actual: HashCode = Hashing.sha256().newHasher().also { hasher ->
                valueTable.get().asFile.inputStream().copyTo(object: OutputStream() {
                    override fun write(b: Int) { hasher.putByte(b.toByte()) }
                    override fun write(b: ByteArray, off: Int, len: Int) { hasher.putBytes(b, off, len) }
                })
            }.hash()
            check(expected == actual) { "ValueTable.txt hash mismatch: expected '$expected', actual '$actual'" }
        }
    }

    compileJava {
        val classfileProvider = destinationDirectory.file("xland/mcmod/enchlevellangpatch/impl/ValueTableHolder.class")
        doLast {
            // Verify that the runtime constant HASH is identical to the compile-time checked SHA-256 sum
            classfileProvider.get().asFile.readBytes()
                .let { ClassReader(it) }
                .accept(object: org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    private var visitedHashField: Boolean = false
                    private var hashFieldValue: Any? = null

                    override fun visitField(
                        access: Int,
                        name: String?,
                        descriptor: String?,
                        signature: String?,
                        value: Any?
                    ): FieldVisitor? {
                        if ("HASH" == name && "Ljava/lang/String;" == descriptor) {
                            visitedHashField = true
                            hashFieldValue = value
                        }
                        return null
                    }

                    override fun visitEnd() {
                        check(visitedHashField) { "String field HASH not found" }
                        check(expectedHash == hashFieldValue) { "ValueTableHolder::HASH mismatch: expected '$expectedHash', actual '$hashFieldValue'" }
                    }
                }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG)
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(when (this.name) {
        "compileTestJava" -> 17
        else -> 8
    })
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(17)
    }
    withSourcesJar()
}

tasks.javadoc {
    javadocTool = javaToolchains.javadocToolFor {
        languageVersion = JavaLanguageVersion.of(25)
        vendor = JvmVendorSpec.MICROSOFT
    }
    isFailOnError = false
    options {
        locale = "en_US"    // this option is invalid in Java 17
        jFlags("-Duser.language=en", "-Duser.country=US")

        encoding = "UTF-8"
        header("LangPatch").apply {
            links(
                "https://docs.oracle.com/en/java/javase/25/docs/api/",
                "https://javadoc.io/doc/com.google.guava/guava/21.0/",
                "https://javadoc.io/doc/org.jetbrains/annotations/26.1.0/",
                "https://javadoc.io/doc/org.apiguardian/apiguardian-api/1.1.2/",
                "https://maven.fabricmc.net/docs/fabric-loader-0.19.3/",
                "https://javadoc.io/doc/org.jspecify/jspecify/1.0.1/",
            )
            tags("implNote:a:Implementation Note")
        }
        include("xland/mcmod/enchlevellangpatch/api/**")
    }
}

tasks.jar {
    from("LICENSE") {
        rename { "META-INF/LICENSE_${project.base.archivesName.get()}" }
    }
    manifest.attributes(
        "Specification-Title"      to "Enchantment Level Language Patch",
        "Specification-Vendor"     to "teddyxlandlee",
        "Specification-Version"    to "1",  // We are version 1 of ourselves
        "Implementation-Title"     to project.name,
        "Implementation-Version"   to project.version,
        "Implementation-Vendor"    to "teddyxlandlee",
        "Implementation-Timestamp" to Instant.now(),
        "MixinConfigs"             to "ellp-forge.mixins.json", // for Forge FML
        "FMLCorePlugin"            to "xland.mcmod.enchlevellangpatch.mixin.LegacyFMLPlugin",
    )
}

//<editor-fold desc="Template Packs" defaultstate="collapsed">
object TemplatePacks {  // break implicit inner class declaration
    abstract class PackTemplate @Inject constructor(@get:Input val templateId: String): Jar() {
        private val stubModId = "lpstub_$templateId"
        private companion object {
            val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
            val pkgEncoder = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

            fun String.encodeBase64Identifier() = pkgEncoder.encode(encodeToByteArray()).replace('-', '$')
            fun String.decodeBase64() = pkgEncoder.decode(this)
            fun CopySpec.renameTo(s: String) = rename { s }
        }

        init {
            description = "Generate $templateId pack"

            val packVersion = run {
                val time = dateFormatter.format(ZonedDateTime.now())
                val patch = project.providers.gradleProperty("template_patch_number").getOrElse("0")
                "$time.$patch"
            }

            val templateProperties = mapOf(
                "pack_id" to stubModId,
                "pack_version" to packVersion,
                "pack_desc" to "Generated stub pack for enchlevel-langpatch: '$templateId'"
            )
            inputs.properties(templateProperties)
            from(project.file("pack_templates/fmj_templates.json")) {
                renameTo("fabric.mod.json")
                expand(templateProperties)
            }
            listOf("META-INF/mods.toml", "META-INF/neoforge.mods.toml").forEach { fn ->
                from(project.file("pack_templates/modinfo_templates.toml")) {
                    renameTo(fn)
                    expand(templateProperties)
                }
            }

            listOf("en_us", "zh_cn", "lzh").forEach { langCode ->
                val targetFile = "assets/langpatch-generated-stubpack/lang/$langCode.json"
                from(project.file("pack_templates/lang/$templateId.json")) {
                    renameTo(targetFile)
                }
            }
            from(project.file("pack_templates/pack.mcmeta")) {
                renameTo("pack.mcmeta")
            }

            archiveFileName.convention(project.provider {
                "lpstub-$templateId-$packVersion.jar"
            })

            genClass()

            destinationDirectory = project.layout.buildDirectory.dir("lpstub")
        }

        fun genClass() {
            val pkgName = "lpstub_${templateId.encodeBase64Identifier()}"
            val classFile = project.layout.buildDirectory.dir("tmp/lpstub").map {
                it.file("$pkgName.bin")
            }
            val className = "$pkgName/a"
            val genClass = project.tasks.register("packTemplateModClass_$templateId") {
                description = "Generate mod class for stub packs"
                val parts = Triple(
                    "yv66vgAAADQAEQE=", // ClassFile Header
                    // CP#1: utf8 modId
                    "AQ==", // Constant '1'
                    // CP#2: utf8 className
                    "BwACAQAQamF2YS9sYW5nL09iamVjdAcABAEAI0xuZXQvbWluZWNyYWZ0Zm9yZ2UvZm1sL2NvbW1" +
                            "vbi9Nb2Q7AQAFdmFsdWUBAB5MbmV0L25lb2ZvcmdlZC9mbWwvY29tbW9uL01vZDsBAA" +
                            "Y8aW5pdD4BAAMoKVYMAAkACgoABQALAQAJR2VuZXJhdGVkAQAEQ29kZQEAClNvdXJjZ" +
                            "UZpbGUBABlSdW50aW1lVmlzaWJsZUFubm90YXRpb25zACEAAwAFAAAAAAABAAEACQAK" +
                            "AAEADgAAABEAAQABAAAABSq3AAyxAAAAAAACAA8AAAACAA0AEAAAABQAAgAGAAEAB3M" +
                            "AAQAIAAEAB3MAAQ==",    // Rest of classfile
                )
                doLast {
                    with(classFile.get().asFile.toPath()) {
                        createParentDirectories()
                        DataOutputStream(outputStream()).use { o ->
                            o.write(parts.first.decodeBase64())
                            o.writeUTF(stubModId)
                            o.write(parts.second.decodeBase64())
                            o.writeUTF(className)
                            o.write(parts.third.decodeBase64())
                        }

                    }
                }
            }
            from(genClass) {
                renameTo("$className.class")
            }
        }
    }
}

tasks.register<TemplatePacks.PackTemplate>("packAllArabic", "all_arabic")
tasks.register<TemplatePacks.PackTemplate>("packAllRoman", "roman")

tasks.register("templatePacks") {
    description = "Generate stub packs"
    dependsOn("packAllArabic", "packAllRoman")
}

tasks.build {
    dependsOn("templatePacks")
}
//</editor-fold>

publishMods {
    file = tasks.jar.flatMap { it.archiveFile }
    modLoaders.addAll("fabric", "forge", "neoforge", "quilt")
    type = providers.gradleProperty("release_type").map(ReleaseType::of)
    changelog = providers.gradleProperty("changelog")
    displayName = "[1.12+/ALL] LangPatch ${project.version}"

    val supportedAncientVersions = listOf("1.13.2", "1.12.2")

    curseforge {
        projectId = "529854"
        minecraftVersionRange {
            start = "1.14"
            end = "latest"
        }
        minecraftVersions.addAll(supportedAncientVersions)
        client = true
        server = false
        accessToken = providers.environmentVariable("CURSEFORGE_API_KEY")
    }

    modrinth {
        projectId = "Lf4kDKU9"
        minecraftVersionRange {
            start = "18w43b"    // the first version to have Fabric
            end = "latest"
            includeSnapshots = true
        }
        accessToken = providers.environmentVariable("MODRINTH_TOKEN")
    }

    modrinth("modrinthLegacy") {
        projectId = "Lf4kDKU9"
        minecraftVersions = supportedAncientVersions

        this@modrinth.modLoaders.also { loaders ->
            loaders.add("forge")
            loaders.add("legacy-fabric")
            loaders.add("ornithe")
        }
        version = "${project.version}-for-legacy"
        accessToken = providers.environmentVariable("MODRINTH_TOKEN")
    }

    additionalFiles.from(
        tasks["packAllArabic"], tasks["packAllRoman"]
    )
}

publishing {
    publications {
        register<MavenPublication>("mavenJava") {
            artifact(tasks.jar)
            artifact(tasks["sourcesJar"])
        }
    }
    repositories {
        mavenLocal()
    }
}

tasks.test {
    useJUnitPlatform()
}
