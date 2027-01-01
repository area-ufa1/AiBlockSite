# Windows Telegram protection implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Install and verify the agreed Android text protection on this Windows laptop.

**Architecture:** Shared C# Telegram policy for separately typed public channel titles and post fragments. Keep the current UI Automation gates, cancellable local field checks, offline inference and Chrome native host.

**Tech Stack:** .NET 9, UI Automation, ONNX, JavaScript MV3, Node, PowerShell 7.

**Spec:** docs/superpowers/specs/2027-01-01-windows-telegram-filter-design.md

## Global constraints

- Only this laptop and the active linked worktree. Preserve existing dirty work and the unpacked extension. No release.
- No private chat access, global result list, saved user text, screenshots, real sensitive pages or network scoring. Test only safe public channels and fabricated data.
- Preserve default search rules, version, IDs, settings, existing app permissions, local model idle release and Roblox.

## Review focus

Check title versus caption, mixed scripts, educational context, URLs and draft payloads. Check stale field and page races and private gating. Check backwards compatibility of the native message.

### Task 1. Shared text and model decisions

**Files:** pc/intent/TelegramIntent.cs, pc/intent/Evaluator.cs, pc/intent/Policy.cs, pc/intent/Checks.cs.

- [x] Run the synthetic Windows baseline and failing acceptance checks for the Android examples in --test. Expected misses on the former policy.
- [x] Implement EvaluateTelegram(string title, string[] lines) returning (bool block, bool ready). Port cues with per-fragment normalization, context, URL and rating handling and preserve ordinary local classification. Run --test expecting all policy, model and existing tests to pass.

### Task 2. Desktop search and public channel capture

**Files:** pc/intent/Desktop.cs, pc/intent/MonitorApp.cs, pc/intent/Checks.cs.

- [x] Test marked headings in real UI Automation row shapes, masked search, 699/700 ms edits and identity changes. Expected new cases fail on the old implementation.
- [x] Extract titles only within confirmed channels. Use shared decisions, retain fresh-window and field checks, clear only the matching global input, and keep stale work out of the overlay. Run --test expecting all cases to pass.

### Task 3. Chrome preview integration

**Files:** pc/intent/Bridge.cs, pc/intent/Checks.cs, pc/intent/chrome/policy.mjs, pc/intent/chrome/worker.mjs, pc/intent/chrome/watch.js, pc/intent/stage.mjs, pc/test/intent.test.js, pc/intent/README.md.

- [x] Cover title versus body and incomplete / personal contexts for previews and native messages. Run node --test pc/test/intent.test.js and --test to observe missing behavior.
- [x] Carry explicit Telegram context through the native request, provide immediate title checks on confirmed previews only and ensure browser search stays separate. Run the full desktop suite and staging checks. Expected all pass.

### Task 4. Integration and local installation

**Files:** Existing Windows installation and the current unpacked extension. Do not commit generated artifacts.

- [x] Verify staged extension scripts and desktop binary with simulated inputs and independent review. Preserve known-good backups. Check changes against the pre-task copies.
- [x] Upgrade only changed binaries and scripts, update recorded hashes, restart only the relevant component and reload only this extension. Verify the running service, real safe channel and global search, ordinary and incognito previews, privacy and category invariants. Expected no unrelated changes. Record any verification limits.
