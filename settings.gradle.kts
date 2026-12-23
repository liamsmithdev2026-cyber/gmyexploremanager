pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "gmyexploremanager"
include(":app")
include(":PdfiumAndroid")
project(":PdfiumAndroid").projectDir = file("third_party/PdfiumAndroid")
include(":AndroidPdfViewer")
project(":AndroidPdfViewer").projectDir = file("third_party/AndroidPdfViewer")
include(":AndroidPdfViewer:android-pdf-viewer")
project(":AndroidPdfViewer:android-pdf-viewer").projectDir = file("third_party/AndroidPdfViewer/android-pdf-viewer")
