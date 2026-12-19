# Local search filtering implementation plan

**Goal** Stop the observed browser-to-channel bypass while keeping ordinary manga available.
**Architecture** A bounded Kotlin rule in core, activated by the built-in adult category, reused by browser and Telegram flows. An Android adapter filters native omnibox edits and checks live fields again before acting.
**Tech stack** Kotlin, Android AccessibilityService, JUnit, Robolectric, signed APK over USB.
**Spec** docs/superpowers/specs/2026-12-19-android-intent-design.md

- [x] Add regression tests for abbreviated, masked, mixed-script, percent-encoded queries, ordinary manga and Story Engine. Implement AdultIntent and wire it through LocalMatcher and CategoryRepository. Exercise Telegram privacy fixtures.
- [x] Test browser field selection for Chrome and Yandex, excluding arbitrary edits and web content. Handle input before the browser debounce and validate active screen before leaving it. Check channel metadata and search.
- [x] Independently review changes, run core and Android tests and release build. Verify identity, permissions and signing key, update only X6837, check a safe blocked example and normal search. No publication.
