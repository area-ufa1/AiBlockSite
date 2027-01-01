# Android Telegram text filter implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Detect marked channels and obfuscated sexual content on Infinix without blocking unrelated searches.

**Architecture:** Apply rules in TelegramContent to confirmed channel titles, individual text fragments and relevant public results. Retain the on-device model and the cancellable input timer. Keep the existing global field and channel recognition gates.

**Tech Stack:** Kotlin, Android accessibility, JUnit, kotlinx-coroutines-test, Gradle, ADB.

**Spec:** docs/superpowers/specs/2027-01-01-android-telegram-text-filter-design.md

## Global constraints
- Android Telegram only, enabled adult category scoped to t.me. Keep the existing exact handle, browser behavior, local model, notice and settings delay.
- No private messages, personal results, groups, bots, drafts, screen capture, stored inputs, external scoring, public release or Windows update.
- Preserve all prior uncommitted work in the verified worktree. Build offline, one worker. Use synthetic inputs for sensitive tests.

## Review focus
- A third-party result with a marked title must leave unrelated searches usable.
- Two innocent posts must never be combined. A URL draft must never supply a cue.
- A plus sign in a sum, age in prose or a news announcement must not count as sexual content.
- A changed field, navigating away or editing before 700 ms must cancel a stale action.
- A lone emoji, ordinary caption, disabled or host-limited category must not cause a new block.

### Task 1. Scope text signals and channel identity

**Files:** core/src/main/kotlin/app/tabguard/core/match/TelegramIntent.kt (new), core/src/main/kotlin/app/tabguard/core/ui/TelegramContent.kt, core/src/test/kotlin/app/tabguard/core/ui/TelegramContentTest.kt.

- [x] Add tests using the existing UI fixtures. Run `gradlew.bat :core:test --tests '*TelegramContentTest*'` and confirm missed blocks before implementation.

```kotlin
assertEquals(VerdictSource.KEYWORD, match(channel("текст", name = "Новости 🔞"), adult))
assertNull(match(channel("Фильм 18+"), adult))
assertNull(match(channel("18 + 19"), adult))
assertNull(match(search("книги", global, post("Кино 🔞, @kino123, 55 subscribers")), adult))
assertNotNull(match(search("@kino123", global, post("Кино 🔞, @kino123, 55 subscribers")), adult))
```

- [x] Implement TelegramIntent.hasAge, onlyAge and matches (String to Boolean). Bound normalization, check explicit forms and nearby contextual cues only within a fragment, remove standalone markers before scoring neutral prose. In TelegramContent.Screen.matchFrom keep the profile handle separate from the title, compare complete result titles and handles, and keep unrelated marked rows out of both scoring paths.
- [x] Repeat the core run including protected surface, disabled, masked, split-post, URL and medical cases. Expect no failures.

### Task 2. Debounce and revalidate

**Files:** app/src/main/kotlin/app/tabguard/service/ScreenCheck.kt, app/src/test/kotlin/app/tabguard/service/ScreenCheckTest.kt, app/src/main/kotlin/app/tabguard/service/TypedQuery.kt, app/src/main/kotlin/app/tabguard/service/TabGuardAccessibilityService.kt, app/src/test/kotlin/app/tabguard/service/TypedQueryTest.kt, TelegramContent.kt from task 1.

- [x] Verify the pre-change miss in `gradlew.bat :app:testDebugUnitTest --tests '*TypedQueryTest*'` using virtual time.

```kotlin
assertEquals(VerdictSource.KEYWORD, checkTypedQuery(apps.last(), "🔞", rules, model)?.source)
assertEquals(700L, testScheduler.currentTime)
```

- [x] Add Screen.matchPausedQuery for the existing 700 ms delay. Keep exact identity checks immediate. Confirm field identity, live content and window before leaving via BlockAction. Ensure marked results cannot short-circuit an age-only query.
- [x] Rerun tests including 699 ms, edits, navigation, host scope and Chrome.

### Task 3. Verify and update Infinix

- [x] Obtain independent review. Fix relevant findings. Run `gradlew.bat :core:test :app:testDebugUnitTest :app:assembleRelease` with the approved signing setup. Verify suite reports, package, same signer and backup.
- [x] Update only the uniquely identified Infinix with `adb install -r`. Verify APK checksum and service. Exercise installed code and model with synthetic screens, including ordinary channels and educational queries. Remove temporary device checks. Record actual results and limitations.

## Проверка на Infinix

Установлена локальная версия 1.8.4-local.5 поверх 1.8.4-local.4. Сертификат прежний, хеш установленного APK совпал с проверенной сборкой. В интерфейсе подтверждены работа службы, включённая категория «Порно» и пауза 20 минут.

Прошли 153 теста ядра и 58 тестов приложения. Перед установкой на телефоне обнаружились ложные срабатывания на анонс фильма и учебную фразу про занятия для взрослых. Оба сценария добавлены в тесты и исправлены. После исправлений на установленной сборке проверены 26 основных блокировок, ещё 4 случая с учебным или нейтральным контекстом рядом с явным сигналом, отдельное срабатывание локальной модели и 56 разрешённых примеров. Прогон включал 13 искусственных экранов и 4 проверки паузы. Срабатывание на отдельную возрастную метку заняло 703–706 мс после начала проверки запроса.

Проверка использовала вымышленные примеры, обработчик экрана из установленного приложения, встроенные словари, начальные ключевые слова и модель устройства. Реальные каналы и переписки не открывались. Автоматический выход из реального канала не проверялся. Названия, подписи и ссылки доступны только в пределах информации, которую Telegram предоставляет службе Android. Для видео и изображений без текстовых признаков гарантий нет.
