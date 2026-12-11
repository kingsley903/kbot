The Gradle distribution is pinned to 8.9 in `gradle-wrapper.properties`.

This source bundle was assembled in an environment without Gradle installed, so the generated `gradle-wrapper.jar` and platform launcher scripts are not included. On a development machine with Gradle 8.9 installed, run:

```bash
gradle wrapper --gradle-version 8.9 --distribution-type bin
```

This generates `gradlew`, `gradlew.bat`, and `gradle/wrapper/gradle-wrapper.jar`. Commit those generated wrapper files with the project, then use `./gradlew testDebugUnitTest` and `./gradlew assembleDebug`.
