// The few parts of Android that phone makers may use and the public SDK leaves out. Only their outlines, to compile against:
// on the phone the real ones are used, and nothing from here ends up in the app.
plugins { `java-library` }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
val sdk = System.getenv("ANDROID_HOME") ?: "${System.getProperty("user.home")}/Library/Android/sdk"
dependencies { compileOnly(files("$sdk/platforms/android-37.2/android.jar")) }
