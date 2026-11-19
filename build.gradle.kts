plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

// Optional: build into a short folder to stay under Windows' path-length limit.
// Use: gradlew assembleDebug -Pdumbmode.buildRoot=C:/some/short/folder
val buildRoot = providers.gradleProperty("dumbmode.buildRoot").orNull
if (buildRoot != null) {
    allprojects {
        layout.buildDirectory.set(file("$buildRoot/${project.name}"))
    }
}
