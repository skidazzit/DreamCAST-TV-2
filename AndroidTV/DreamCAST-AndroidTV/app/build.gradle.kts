import java.awt.RenderingHints
import java.net.URI
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import org.gradle.api.tasks.PathSensitivity

abstract class GenerateDreamcastBranding : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val artwork: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val source = ImageIO.read(artwork.get().asFile)
        val drawables = outputDirectory.dir("drawable-nodpi").get().asFile
        drawables.mkdirs()

        fun writeLogo(name: String, x: Int, y: Int, width: Int, height: Int, outputWidth: Int, outputHeight: Int) {
            val image = BufferedImage(outputWidth, outputHeight, BufferedImage.TYPE_INT_RGB)
            val graphics = image.createGraphics()
            try {
                graphics.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC
                )
                graphics.drawImage(source.getSubimage(x, y, width, height), 0, 0, outputWidth, outputHeight, null)
            } finally {
                graphics.dispose()
            }
            ImageIO.write(image, "png", drawables.resolve("$name.png"))
        }

        writeLogo("dreamcast_app_icon", 112, 196, 710, 710, 512, 512)
        writeLogo("dreamcast_tv_banner", 51, 316, 832, 468, 320, 180)
        writeLogo("dreamcast_app_header", 170, 331, 594, 442, 297, 221)
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
val sportsDbProxyUrl = providers.gradleProperty("sportsDbProxyUrl")
    .orElse(providers.environmentVariable("SPORTSDB_PROXY_URL"))
    .map { value ->
        if (value.isBlank()) return@map ""
        val url = URI(value.trim())
        require(url.scheme == "https" && url.host != null && url.userInfo == null &&
            url.query == null && url.fragment == null) { "The SportsZone proxy must be an HTTPS URL without credentials, a query, or a fragment." }
        url.toASCIIString().trimEnd('/')
    }.orElse("https://dreamcast-sports-proxy.onrender.com")

android {
    namespace = "tv.dreamcast.android"
    compileSdk = 35
    defaultConfig {
        applicationId = "tv.dreamcast.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "0.1.13"
        buildConfigField("String", "SPORTSDB_PROXY_URL", "\"${sportsDbProxyUrl.get()}\"")
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}
androidComponents {
    onVariants { variant ->
        val branding = tasks.register<GenerateDreamcastBranding>("generate${variant.name.replaceFirstChar { it.uppercaseChar() }}DreamcastBranding") {
            artwork.set(rootProject.layout.projectDirectory.file("../../dreamcast-new-logo.png"))
            outputDirectory.set(layout.buildDirectory.dir("generated/res/dreamcastBranding/${variant.name}"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(branding, GenerateDreamcastBranding::outputDirectory)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("org.videolan.android:libvlc-all:3.6.5")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.googlecode.plist:dd-plist:1.28")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
