# Android Local Guard Implementation Plan

**Goal** — Apply on-device text filtering to browsers and Telegram on Infinix.
**Architecture** — Gate Telegram extraction by screen structure, run matching locally, revalidate before leaving, remove external effects from the Android service.
**Tech Stack** — Kotlin, Android Accessibility, Room, JUnit, Robolectric.
**Spec** — docs/superpowers/specs/2026-12-18-android-local-guard-design.md

## Global Constraints
Preserve app.tabguard data and signer. No remote classification or clipboard, screenshots, personal messages, PC changes or publication. Use the existing adult category and 20 minute pause.

## Review Focus
Private message resembling a channel header, global results, stale channel on back, external intent or clipboard leakage, disabled category.

### Task 1: Local blocking
**Files** — BlockAction.kt, BlockActionTest.kt, TabGuardAccessibilityService.kt, AndroidManifest.xml, SetupCard.kt, MainActivity.kt, LockUi.kt, strings.xml.
**Interfaces** — Keep BlockAction.perform(tab, block) and make it local.
- [ ] Assert no clipboard, outgoing activity or stale navigation in BlockActionTest. Run :app:testDebugUnitTest and observe failure.
- [ ] Use back and a neutral toast, remove remote integration from service, UI and manifest. Check all app tests and commit.

### Task 2: Telegram text filter
**Files** — core TelegramContent.kt, TelegramContentTest.kt, NodeAdapter.kt, TabGuardAccessibilityService.kt, accessibility_service.xml.
**Interfaces** — TelegramContent.extract(UiNode) returns a bounded snapshot or null. The service passes only current matches to BlockAction.perform.
- [ ] Test safe and prohibited channel posts, visible links, search, deceptive chat headers, bots, hidden nodes, private results, stale transitions and disabled rules. Observe failure in :core:test.
- [ ] Extract supported screens, check the existing local lists, recheck current screen before exiting. Run :core:test :app:testDebugUnitTest :app:assembleRelease and commit.

## Device verification
Check signer against installed APK. Update in place, verify setup, service and benign browser and Telegram navigation plus harmless block probes. Keep user data and old APK. No public release.
