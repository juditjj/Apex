// Top-level build file where you can add configuration options common to all sub-projects/modules.
// Top-level build file
plugins {
    // These aliases come from your libs.versions.toml file
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false

    // Add this line to define the Google Services plugin version
    id("com.google.gms.google-services") version "4.4.1" apply false
}