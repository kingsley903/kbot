The Gradle distribution is pinned to 8.9 in `gradle-wrapper.properties`, and the
wrapper JAR plus `gradlew` / `gradlew.bat` launchers are committed in this project.
No Android Studio is required: with JDK 17+ and the Android SDK on the machine, build
from VS Code's terminal (or the "Kbot: build debug APK" task in `.vscode/tasks.json`):

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

`local.properties` (git-ignored) must point at your SDK, e.g. `sdk.dir=C:/Android/Sdk`,
or set the `ANDROID_HOME` environment variable.
