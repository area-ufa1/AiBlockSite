# YouTube player hardening

**Goal** Strengthen the existing Kotlin service in place, without new permissions.
- [x] Reproduce end and swipe UI, collect only layout markers. Test Shorts grids, ordinary result rows, end prompts, drawer and control labels using core tests.
- [x] Add fast recognition and safe native dismissals in YouTubeGuard, target only the active YouTube surface. Keep the window and system bar checks. Cover identified suggestions and results. Preserve other filters.
- [x] Review independently, run core and Android tests and signed build. Check signature, upgrade Infinix, verify actual player, navigation, Shorts and service. Record remaining limitations.
