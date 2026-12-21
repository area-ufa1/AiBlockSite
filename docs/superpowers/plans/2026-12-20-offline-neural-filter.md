# Offline neural filter implementation plan

Use superpowers:executing-plans. Spec in docs/superpowers/specs/2026-12-20-offline-neural-filter-design.md.
Build a Kotlin text policy shared between approved surfaces. Feed WordPiece IDs into the packaged ONNX model on a worker thread.

## Review focus
Mixed Telegram screens, late results, malformed inputs, CPU or memory cost and model failures must leave the user safe. No raw text in storage. Preserve the scope in the spec.

## Core
- [x] In core/src/test/kotlin/app/tabguard/core add regressions to ui/TelegramContentTest.kt and match/AdultIntentTest.kt for unsafe queries, neutral manga, channel descriptions, mixed lists and drafts. Run :core:test and confirm failure.
- [x] In core/src/main/kotlin/app/tabguard/core implement match/NeuralFilter.kt and WordPiece.kt. Add contextual rules and handle approved Telegram lines individually. Check thresholds, token IDs, cancellation and disabled categories. Test and commit.
## Android
- [x] Verify expected model outputs for the original phrases and controls. Package versioned model assets in app/src/main/assets/rubert and use ai.onnxruntime in app/build.gradle.kts.
- [x] Implement service/OnDeviceModel.kt in app/src/main/kotlin/app/tabguard, wire the browser and Telegram checks into TabGuardAccessibilityService and TabPipeline. Preserve rules on failure and recheck before leaving. Update disclosure and test.
- [x] Run :core:test :app:testDebugUnitTest :app:assembleRelease, review all changes independently, resolve findings. Sign, verify identity, install in place and exercise the installed model and Telegram fixtures offline. Verify service binding and settings when unlocked. Commit only related paths.
