# Fremdbestandteile

Gilt für den Quellcode und die APK von d6 Remote 0.1.1. Die Angaben zu den Lizenzen stammen aus den POM-Dateien der
Bibliotheken. Die Liste entspricht den Abhängigkeiten zur Laufzeit (`releaseRuntimeClasspath`); durch die Verkleinerung
(R8) kann die APK weniger davon enthalten. Die APK selbst enthält nur einen Teil der Lizenztexte, die Hinweise stehen
hier.

## Apache License 2.0

Volltext: [licenses/Apache-2.0.txt](licenses/Apache-2.0.txt)

- AndroidX / Jetpack (The Android Open Source Project): activity, annotation, arch core, asynclayoutinflater, autofill,
  collection, Compose (animation, foundation, material ripple, material3, runtime, ui), concurrent-futures,
  coordinatorlayout, core, cursoradapter, customview, documentfile, drawerlayout, emoji2, exifinterface, fragment,
  graphics-path (mit nativer Bibliothek), graphics-shapes, interpolator, legacy-support, lifecycle, loader,
  localbroadcastmanager, navigationevent, print, profileinstaller, savedstate, slidingpanelayout, startup,
  swiperefreshlayout, tracing, versionedparcelable, viewpager, window
- Kotlin Standard Library (JetBrains)
- kotlinx.coroutines und kotlinx.serialization (JetBrains)
- JetBrains Java Annotations
- JSpecify
- javax.inject
- Guava ListenableFuture
- Firebase: firebase-annotations, firebase-components, firebase-encoders, firebase-encoders-json
- Google Datatransport: transport-api, transport-backend-cct, transport-runtime

## Android Software Development Kit License

Keine Open-Source-Lizenz, Bedingungen: <https://developer.android.com/studio/terms.html>

- `com.google.android.gms:play-services-base` 18.1.0
- `com.google.android.gms:play-services-basement` 18.1.0
- `com.google.android.gms:play-services-tasks` 18.0.2
- `com.google.android.odml:image` 1.0.0-beta1

## ML Kit Terms of Service

Keine Open-Source-Lizenz, Bedingungen: <https://developers.google.com/ml-kit/terms>

- `com.google.android.gms:play-services-code-scanner` 16.1.0
- `com.google.mlkit:barcode-scanning-common` 17.0.0
- `com.google.mlkit:common` 18.9.0
- `com.google.mlkit:vision-common` 17.0.0

## Werkzeug im Quellcode (nicht Teil der APK)

- Gradle Wrapper (`gradlew`, `gradle/wrapper/gradle-wrapper.jar`), Gradle Inc., Apache License 2.0
