import java.io.File
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

val keystoreProperties = Properties().apply {
    providers
        .fileContents(rootProject.layout.projectDirectory.file("keystore.properties"))
        .asText
        .orNull
        ?.let { content -> load(content.reader()) }
}

fun releaseSigningValue(envName: String, propertyName: String): String? =
    providers.environmentVariable(envName).orNull?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseStoreFilePath = releaseSigningValue("RELEASE_STORE_FILE", "storeFile")
val releaseStorePassword = releaseSigningValue("RELEASE_STORE_PASSWORD", "storePassword")
val releaseKeyAlias = releaseSigningValue("RELEASE_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = releaseSigningValue("RELEASE_KEY_PASSWORD", "keyPassword")

val missingSigningEntries = listOfNotNull(
    "RELEASE_STORE_FILE / storeFile".takeIf { releaseStoreFilePath == null },
    "RELEASE_STORE_PASSWORD / storePassword".takeIf { releaseStorePassword == null },
    "RELEASE_KEY_ALIAS / keyAlias".takeIf { releaseKeyAlias == null },
    "RELEASE_KEY_PASSWORD / keyPassword".takeIf { releaseKeyPassword == null },
)
if (missingSigningEntries.isNotEmpty() && (missingSigningEntries.size < 4)) {
    throw GradleException(
        "Incomplete release signing configuration. Missing: ${missingSigningEntries.joinToString(", ")}",
    )
}

// Opt-in flag for local release testing without a release keystore: -PdebugSignRelease=true.
// Left false by default so release builds without signing credentials emit clean unsigned APKs.
val debugSignRelease = providers.gradleProperty("debugSignRelease")
    .map { it.equals("true", ignoreCase = true) }
    .orElse(false)
    .get()

android {
    namespace = "com.kcalio.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.kcalio.app"
        minSdk = 30
        targetSdk = 37
        versionCode = 5
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    androidResources {
        localeFilters += "en"
    }

    packaging {
        jniLibs {
            // Compress .so libraries in directly distributed multi-ABI APKs (GitHub Releases / F-Droid).
            // Cuts both APK download size and installed storage footprint (only one ABI is extracted).
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "DebugProbesKt.bin",
                "META-INF/*.version",
                "META-INF/androidx/**",
                "META-INF/native-image/**",
            )
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("foss") {
            dimension = "distribution"
            buildConfigField("boolean", "ENABLE_ON_DEVICE_NANO", "false")
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"foss\"")
        }
        create("full") {
            dimension = "distribution"
            buildConfigField("boolean", "ENABLE_ON_DEVICE_NANO", "true")
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"full\"")
        }
    }

    signingConfigs {
        if (
            releaseStoreFilePath != null &&
            releaseStorePassword != null &&
            releaseKeyAlias != null &&
            releaseKeyPassword != null
        ) {
            create("release") {
                storeFile = rootProject.layout.projectDirectory.asFile.resolve(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            vcsInfo {
                // Omit META-INF/version-control-info.textproto for clean, deterministic release APKs.
                include = false
            }
            signingConfig = signingConfigs.findByName("release")
                ?: if (debugSignRelease) signingConfigs.getByName("debug") else null
            ndk {
                // Keep ARM ABIs for real Android 11+ devices; debug builds keep x86/x86_64 for emulators.
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
            optimization {
                enable = true
            }
        }
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isReturnDefaultValues = false
            all {
                it.jvmArgs("--enable-native-access=ALL-UNNAMED")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

@CacheableTask
abstract class GenerateLegalMarkdownSourcesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val privacyPolicyFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val termsOfUseFile: RegularFileProperty

    @get:Input
    abstract val targetPackage: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val privacyMarkdown = readAndValidate(
            file = privacyPolicyFile.get().asFile,
            label = "PRIVACY_POLICY.md",
        )
        val termsMarkdown = readAndValidate(
            file = termsOfUseFile.get().asFile,
            label = "TERMS_OF_USE.md",
        )
        val pkg = targetPackage.get()
        val outFile = outputDir.get().asFile
            .resolve(pkg.replace('.', File.separatorChar))
            .resolve("LegalMarkdownSources.kt")
        outFile.parentFile.mkdirs()

        val generatedSource = buildString {
            appendLine("// Generated from root PRIVACY_POLICY.md and TERMS_OF_USE.md. Do not edit.")
            appendLine("package $pkg")
            appendLine()
            appendLine("internal object LegalMarkdownSources {")
            appendMarkdownProperty("PRIVACY_POLICY_MARKDOWN", privacyMarkdown)
            appendLine()
            appendMarkdownProperty("TERMS_OF_USE_MARKDOWN", termsMarkdown)
            appendLine("}")
        }
        outFile.writeText(generatedSource, Charsets.UTF_8)
    }

    private fun readAndValidate(file: File, label: String): String {
        if (!file.isFile) {
            throw GradleException("Missing required legal source file: ${file.absolutePath}")
        }
        val normalized = file.readText(Charsets.UTF_8)
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        if (normalized.isBlank()) {
            throw GradleException("Legal source file $label is empty.")
        }
        if (!Regex("""(?m)^#\s+\S""").containsMatchIn(normalized)) {
            throw GradleException("Legal source file $label must contain an H1 (# Title) heading.")
        }
        if (!normalized.contains("**Effective Date:**")) {
            throw GradleException("Legal source file $label must declare **Effective Date:**.")
        }
        if (!normalized.contains("**Last Updated:**")) {
            throw GradleException("Legal source file $label must declare **Last Updated:**.")
        }
        if (!Regex("""(?m)^##\s+\S""").containsMatchIn(normalized)) {
            throw GradleException("Legal source file $label must contain at least one H2 (## ) section.")
        }
        val forbiddenLink = Regex("""\]\((http://|javascript:|data:)""", RegexOption.IGNORE_CASE)
            .find(normalized)
        if (forbiddenLink != null) {
            throw GradleException(
                "Legal source file $label contains a non-HTTPS link (${forbiddenLink.groupValues[1]}).",
            )
        }
        return normalized
    }

    private fun StringBuilder.appendMarkdownProperty(name: String, content: String) {
        val chunkSize = 4_000
        appendLine("    val $name: String = buildString(${content.length}) {")
        var offset = 0
        while (offset < content.length) {
            val end = minOf(offset + chunkSize, content.length)
            val chunk = content.substring(offset, end)
            append("        append(\"")
            append(escapeKotlinString(chunk))
            appendLine("\")")
            offset = end
        }
        appendLine("    }")
    }

    private fun escapeKotlinString(text: String): String = buildString(text.length + 32) {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}

abstract class VerifyFossDependenciesTask : DefaultTask() {
    @get:Input
    abstract val resolvedComponentCoordinates: ListProperty<String>

    @TaskAction
    fun verify() {
        val forbiddenPrefixes = listOf(
            "com.google.mlkit",
            "com.google.android.gms",
            "com.google.android.datatransport",
            "com.google.firebase",
        )
        val violations = resolvedComponentCoordinates.get()
            .filter { coord ->
                forbiddenPrefixes.any { prefix ->
                    coord.startsWith("$prefix:") || coord.startsWith("$prefix.")
                }
            }
            .distinct()
            .sorted()
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Forbidden proprietary dependencies found in fossReleaseRuntimeClasspath:\n" +
                    violations.joinToString("\n") { " - $it" },
            )
        }
    }
}

androidComponents {
    onVariants { variant ->
        val taskName = "generate${variant.name.replaceFirstChar { it.uppercaseChar() }}LegalMarkdownSources"
        val generateTask = tasks.register<GenerateLegalMarkdownSourcesTask>(taskName) {
            privacyPolicyFile.set(rootProject.layout.projectDirectory.file("PRIVACY_POLICY.md"))
            termsOfUseFile.set(rootProject.layout.projectDirectory.file("TERMS_OF_USE.md"))
            targetPackage.set("com.kcalio.app.ui.settings.legal")
        }
        variant.sources.kotlin?.addGeneratedSourceDirectory(
            generateTask,
            GenerateLegalMarkdownSourcesTask::outputDir,
        )
    }

    onVariants(selector().withFlavor("distribution" to "foss").withBuildType("release")) { variant ->
        val coordsProvider = variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map { root ->
            val visited = LinkedHashSet<ResolvedComponentResult>()
            val queue = ArrayDeque<ResolvedComponentResult>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val component = queue.removeFirst()
                if (visited.add(component)) {
                    for (dep in component.dependencies) {
                        if (dep is ResolvedDependencyResult) {
                            queue.add(dep.selected)
                        }
                    }
                }
            }
            visited.mapNotNull { component ->
                (component.id as? ModuleComponentIdentifier)?.let { id ->
                    "${id.group}:${id.module}:${id.version}"
                }
            }
        }
        tasks.register<VerifyFossDependenciesTask>("verifyFossDependencies") {
            group = "verification"
            description = "Verifies that fossReleaseRuntimeClasspath contains zero proprietary Google dependencies."
            resolvedComponentCoordinates.set(coordsProvider)
        }
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

configurations.matching {
    it.name.endsWith("UnitTestCompileClasspath") || it.name.endsWith("UnitTestRuntimeClasspath")
}.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("androidx.sqlite:sqlite-bundled-android"))
            .using(module("androidx.sqlite:sqlite-bundled-jvm:2.7.1"))
        substitute(module("androidx.sqlite:sqlite-android"))
            .using(module("androidx.sqlite:sqlite-jvm:2.7.1"))
        substitute(module("androidx.sqlite:sqlite-async-android"))
            .using(module("androidx.sqlite:sqlite-async-jvm:2.7.1"))
        substitute(module("androidx.datastore:datastore-core-android"))
            .using(module("androidx.datastore:datastore-core-jvm:1.3.0"))
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore.tink)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.google.tink.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.onnxruntime.android)
    implementation(libs.zxing.cpp.android)
    "fullImplementation"(libs.mlkit.genai.prompt)
    "fullImplementation"(libs.mlkit.genai.schema)

    ksp(libs.androidx.room3.compiler)
    "kspFull"(libs.mlkit.genai.schema.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.room3.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    "benchmarkImplementation"(libs.androidx.compose.runtime.tracing)
}
