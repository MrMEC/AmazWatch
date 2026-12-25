plugins { id("org.jetbrains.kotlin.jvm") }

kotlin { jvmToolchain(17) }

dependencies { testImplementation(kotlin("test")) }

tasks.test {
    useJUnitPlatform()
    systemProperty("faceforge.out", layout.buildDirectory.dir("sample-face").get().asFile.path)
}
