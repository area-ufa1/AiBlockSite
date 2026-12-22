# Roblox developer mode Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Keep Studio, Player's menu and normal testing of the allowed game accessible on this PC.
**Architecture:** Per-user Windows tray owns local settings. Associate a signed desktop client and its open Player log using the Windows file handle PID list. Chrome receives only authorized rule snapshots via Native Messaging, retaining a local copy.
**Tech Stack:** .NET Framework WinForms and in-box csc (no SDK, runtime install or external packages), Windows Authenticode, MV3 JS, Node test.
**Spec:** docs/superpowers/specs/2026-12-22-roblox-developer-mode-design.md

## Global Constraints
Only current Windows user, no elevated service, no game edits, account reads or journal copies. No actual game IDs in source. Menu has no timeout. Default off. 5 seconds for incomplete joins, 2 seconds for graceful close, 20 minutes before weaker settings with 5 minutes for confirmation. Keep per-user recovery. Gate enforcement on successful observation.

## Review Focus
- A replay of an old join must not close the current menu.
- Duplicate or incomplete lines cannot restart an unknown deadline.
- Never close Studio, a recycled PID, or a replacement instance.
- Browser cache must survive worker restarts without affecting other categories.
- No unlock from restart or a stale snapshot.

### Task 1: Policy and identity
- [ ] In pc/windows/Tests.cs write assertions for Feed(line,now) and Block(settings,now) covering menus, 4999/5000 ms, exits, duplicates, same universe/new place, wrong universe, malformed input and transition races. Run pc/windows/build.ps1 and see missing code.
- [ ] Implement Policy.cs (Settings and JoinState), Player.cs (signed user process and fresh journal binding, tail only complete records, safe close), build.ps1 and diagnostics in Program.cs. Assert Settings.CanEdit at 1199999/1200000/1500000 ms, ID syntax and loss of identity. Run build.ps1, expect exit 0. Commit only tested Windows files.
- [ ] Probe menu and normal Block Duels launch read-only. If attribution cannot be verified, keep monitor in observation mode.

### Task 2: Windows settings and installation
- [ ] Test snapshot, deadline persistence, graceful close on a disposable child, stale process and independent window. Confirm failures first.
- [ ] Implement pc/windows/Tray.cs, Native.cs and install.ps1. Atomic per-user settings, one tray instance, timed opt-out and recovery. Host com.tabguard.roblox accepts only the configured extension, replies {version,enabled,places} with decimal strings. Build and check framing, autostart and removal. Commit Windows changes.

### Task 3: Chrome
- [ ] Write pc/test/roblox.test.js cases for disabled rules, exact ID, language, lookalikes, catalog, game page, login, resources, SPA, offline cache and recovery. Run npm.cmd test in pc, expect failure.
- [ ] Add pc/extension/src/roblox.js, content/roblox.js, local block page and register in manifest.json and src/background.js. Only act for existing Roblox game hosts. Verify npm.cmd test passes. Commit only extension and tests.

### Task 4: Acceptance
- [ ] Review combined branch independently. Compare installed extension to baseline and back up affected files, preserve profile and extension ID. Verify actual browser/desktop bridge. Exercise menu, allowed launch, temporary isolated deny test on owner's own game, recovery and return to allowed state. No public release. Record actual evidence and limitations.
