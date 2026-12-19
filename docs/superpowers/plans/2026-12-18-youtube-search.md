# YouTube search implementation plan

**Goal** Keep search and direct normal playback available on Infinix without browse feeds.

**Architecture** Kotlin policy in core, Android service adapter and bounded panels, existing DataStore and Compose lock controls. No new permissions.

- [x] Write failing core UI policy and MainViewModel lock tests. Check app and site fixtures against observed UI.
- [x] Implement YouTubeSearch policy and Android YouTubeGuard. Cover browse and suggestions, clip at player bottom, hide navigation in results, leave Shorts, clean up on exit.
- [x] Wire SettingsStore, MainViewModel and Compose to the lock. Preserve other filters. Run core and Android tests, independent review and signed release build.
- [x] Verify package, signature and permissions. Update only X6837 using adb install -r. Check service, settings, app and Chrome search, video and denied routes, then clean up test screens. No push.
