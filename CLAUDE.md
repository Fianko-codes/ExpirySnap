
# ExpirySnap — Development Instructions

## Product
ExpirySnap is an offline-first Android application that
helps users scan, record, and receive reminders for food
expiry and best-before dates.

## Tech stack
- Kotlin
- Jetpack Compose + Material 3
- CameraX
- ML Kit on-device text recognition
- Room database with KSP
- WorkManager
- Android notification APIs
- Gradle Kotlin DSL

## Architecture
Use MVVM with a repository layer.

Organize the app into:
- ui
- data
- domain
- camera
- ocr
- notifications

## Engineering rules
1. Prefer official stable AndroidX dependencies.
2. Consult current Android documentation for versions.
3. Never invent dependency versions or Android APIs.
4. Build after each meaningful implementation step.
5. Use the Gradle wrapper.
6. Fix compilation failures before adding more features.
7. Write unit tests for date parsing and storage logic.
8. Keep the core application fully offline.
9. Do not add Firebase, cloud APIs, authentication,
   subscriptions, or advertising without approval.
10. Do not modify signing keys or release credentials.
11. Do not commit secrets or local SDK configuration.

## Product requirements
- Manual food-item entry.
- Camera-based printed-date recognition.
- Mandatory confirmation before saving detected dates.
- Distinguish EXP, USE BY, BEST BEFORE, and MFG labels.
- Store records locally.
- Remind users before the selected dates.
- Support editing, deleting, and marking items consumed.
- Respect permissions and accessibility settings.

## UX
Build a polished, minimal native Android interface.

Design principles:
- Fast primary workflow.
- Clean Material 3 components.
- Clear loading, empty, and error states.
- Accessible controls and text contrast.
- Functional light and dark themes.
- No unnecessary animations.

## Workflow
Before implementation:
- Inspect the existing project.
- Identify the smallest working milestone.
- Explain proposed dependencies and file changes.

After implementation:
- Run the relevant build.
- Run available tests.
- Report actual results.
- Never claim a test passed without running it.

Implement incrementally:
1. Project foundation
2. Manual item tracking
3. Camera integration
4. OCR and date parsing
5. Reminders
6. Testing and UI polish
7. Release preparation
