---
name: camerax-android-style
description: Personal Android (Kotlin + Jetpack Compose + CameraX) code style profile derived from arindamxd/camerax-android. Use this before writing or editing any Kotlin/Android code in the mobile app, even if the task does not mention style explicitly.
---

# Android Code Style Profile (camerax-android)

Applied to single-module Kotlin + Jetpack Compose + CameraX Android codebases using package-level Clean Architecture.

## 1. Architecture & Layering

Organize code inside a single `:app` module using strict package-level Clean Architecture (`ui -> domain <- data`, plus `di` and `util`). Never let UI (`Activity`, `Fragment`, `Composable`, `ViewModel`) import or construct data-layer implementations directly; route all calls through `CameraInteractors` and `UseCase` classes.

```kotlin
// Do: ViewModel depends only on interactors/use cases
class CameraViewModel(
    private val interactors: CameraInteractors,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val dispatchers: AppDispatchers = AppDispatchers(),
    initialState: CameraUiState = CameraUiState()
) : ViewModel()

// Do: Thin invokable UseCase wrapping repository
class CapturePhoto(private val repository: CameraRepository) {
    suspend operator fun invoke(
        outputDirectory: File,
        lens: CameraLens,
        effect: EffectMode,
        motionPhoto: Boolean
    ): Result<File> = repository.capturePhoto(outputDirectory, lens, effect, motionPhoto)
}
```

```kotlin
// Don't: Construct CameraSession or call File/MediaStore directly from UI or ViewModel
val session = CameraSession(context) // forbidden in ui/
```

Manual composition root lives in `di/AppContainer.kt` (no Hilt/Dagger unless requested). Inject `AppDispatchers` so IO stays off the main thread and tests can swap dispatchers.

## 2. Naming & File Organization

- **Packages**: feature/layer-based (`ui/home/camera/`, `domain/usecase/`, `domain/repository/`, `data/camera/`, `di/`, `util/`).
- **Classes & Files**: `PascalCase`; one primary responsibility per file (`CameraGlassButton.kt`, `ColorEffectAnalyzer.kt`), while cohesive thin use cases or data models can be grouped (`CameraUseCases.kt`, `CameraModels.kt`).
- **State & Flows**: backing field `_uiState` (`MutableStateFlow`) exposed as `uiState` (`StateFlow`); one-shot events use `_event` (`MutableSharedFlow`) exposed as `SharedFlow`.
- **Booleans**: descriptive flags without redundant prefixes when clear in context (`compact`, `persistent`, `processing`, `muted`), or `is*` for capability/state checks.

```kotlin
private val _uiState = MutableStateFlow(initialState)
val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()
private val _externalCaptureReady = MutableSharedFlow<File>(extraBufferCapacity = 1)
val externalCaptureReady: SharedFlow<File> = _externalCaptureReady.asSharedFlow()
```

## 3. Function & Composable Style

- Use named parameters with sensible defaults (`modifier: Modifier = Modifier`, `compact: Boolean = false`) on Composables and constructors.
- Keep Compose UI components stateless and reusable: hoist state and callbacks (`onClick: () -> Unit`), centralize shared visual constants (`val ChromeControlSize = 44.dp`).
- Guard `ImageAnalysis.Analyzer` re-entrancy with `@Volatile private var processing = false` and always close `ImageProxy` in `finally`.

```kotlin
@Composable
fun CameraGlassButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    diameter: Dp? = null
) {
    val size = diameter ?: if (compact) 40.dp else ChromeControlSize
    // ...
}
```

## 4. Error Handling & Logging

- **Repository / UseCase boundary**: return Kotlin `Result<T>` for failable operations (`capturePhoto`, `startRecording`) rather than throwing raw exceptions to the ViewModel.
- **Background frame/analyzer loop**: catch `Throwable`, log via `Logger.error(TAG, message, error)`, and clean up resources in `finally` without crashing the camera pipeline.

```kotlin
try {
    // frame processing
} catch (error: Throwable) {
    Logger.error(TAG, "Effect processing failed: ${error.message}", error)
} finally {
    imageProxy.close()
    processing = false
}
```

## 5. Comments & KDoc

- Public types and composition-root classes carry concise KDoc tagged with their architectural layer (`App:`, `DI:`, `Domain:`, `Data:`, `Presentation:`, `Util:`).
- Inline comments explain *why* (threading constraints, memory reuse, CameraX quirks), not *what*.

```kotlin
/**
 * Presentation: live-feed UI state. Calls [CameraInteractors] only — never [CameraSession].
 */
```

## 6. Testing Style

- Prefer lightweight hand-written **Fakes** (`FakeCameraRepository`, `FakeMediaRepository`) over heavy mocking frameworks.
- Use `kotlinx.coroutines.test.runTest` for suspend use cases.
- Name tests as `<unit>_<expectedBehavior>` using JUnit 4 `@Test` and `assertEquals` / `assertTrue`.

```kotlin
@Test
fun capturePhoto_returnsRepositoryResult() = runTest {
    val camera = FakeCameraRepository()
    val file = File("still.jpg")
    camera.captureResult = Result.success(file)
    val result = CapturePhoto(camera)(
        outputDirectory = File("out"),
        lens = CameraLens.BACK,
        effect = EffectMode.NONE,
        motionPhoto = false
    )
    assertEquals(file, result.getOrNull())
}
```

## 7. What NOT to Default To

- **Do not** split the app into multiple Gradle modules (`:core`, `:feature`, `:data`) — keep package-level Clean Architecture inside `:app`.
- **Do not** introduce Hilt/Koin when `AppContainer` + `ViewModelProvider.Factory` already wires dependencies cleanly.
- **Do not** use Mockito/MockK when simple `Fake*` implementations of domain repository interfaces suffice.
- **Do not** compact multiple statements onto one line with semicolons (`;`); use standard Kotlin formatting with 4-space indentation.
