# Local PC intent protection Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Protect Chrome searches, Telegram previews and reliably identified desktop broadcasts on the owner's laptop, and measure the memory cost.
**Architecture:** Keep the extension, a per-user Windows coordinator with a restricted native bridge and one lazy inference process. The coordinator handles confirmed desktop channel surfaces without uploading data.
**Tech Stack:** MV3, .NET 9 Windows, ONNX Runtime 1.29, Android RuBERT assets, existing node:test.
**Spec:** docs/superpowers/specs/2026-12-22-pc-local-intent-design.md

## Global Constraints
No private chat text, no full-window text snapshots, no screenshots of Telegram, no user data logs, no new remote analysis, 60 seconds of inactivity until worker exit, one inference thread. Existing Roblox and Android untouched. Local installation only.

## Review Focus
- No reads from personal chats, mixed result lists, editor fields or share payloads even during a switch.
- No delayed verdict can redirect an unrelated page or block a newly selected chat.
- Plain pet care, medical questions and short search fragments remain usable.
- No bypass via URL escaping, Cyrillic confusables, Telegram handoff or the existing ChatGPT handler.
- Concurrent clients do not create one model per tab. Model crashes and unloading must not disable the rules.

### Task 1: Local classifier and worker
- [x] Write pc/intent self-tests calling Policy.Decide(string) and Model.Score(string). Run before implementation and observe missing definitions.
- [x] Implement pc/intent/Policy.cs, Model.cs, Program.cs and build metadata. Reuse tokenization and 0.70 threshold with measured calibration. Handle one request at a time. Test original and controls, unknown language, limits and private fields. Commit only source.
### Task 2: Chrome and bridge
- [x] Write pc/test/intent.test.js first. Confirm failure. Add pc/intent/chrome modules and stage.mjs, content guard, manifest entries, local block page and background hookup. Implement pc/intent/Bridge.cs for length-limited messages with origin and account restriction.
- [x] Run npm.cmd --prefix pc test and end-to-end framing tests. Check off-host and draft rejection, stale replies, fallback rules, disabled category and unchanged Roblox before commit.
### Task 3: Desktop and installation
- [x] Write negative desktop tests for unknown chat, group, bot, private UI, stale identity. Use pc/intent/Desktop.cs to restrict the reader to confirmed channel controls and their associated surface. Test without personal messages. Do not use a full-window snapshot.
- [x] Add reversible install and explicit recovery in pc/intent. Preserve Chrome ID and rollback assets. Test isolated installation and desktop state transitions. Review all changes independently.
### Task 4: Acceptance
- [x] Deploy locally, verify browser bridge and desktop within permission, measure working set and private memory of dedicated processes with repeated synthetic queries, observe actual worker shutdown after 60 seconds and retest. Document gaps and leave protection enabled.

### Local acceptance, 22 December 2026

- 117 Node tests and 48 Windows checks passed. The Chrome native API requires an object with a lines field. Verified in the real extension through an offline self-test and a signal owned by the installed Windows process. Also checked local Playwright responses in the existing Chrome profile for the original search and a synthetic Telegram post. Chrome detaches Playwright on extension navigation. The local block page title appeared in the target window.
- The official Telegram channel on this laptop exposed a channel action and two visible posts, represented as list items without a class name. Normal check allowed the channel. The forced test covered it for 2.5 seconds. No personal chats were used as test data. Private surfaces and stale identity were tested using negative fixtures.
- The scope is the active installation. The original extension files are backed up. Verified rollback with complete and incomplete copies, native messaging registration, startup and deployed hashes. No changes to Roblox, Android or remote releases.
- On the final native build the dedicated processes used 51.4 MiB working set before a cold test, up to 208.9 MiB during the six-request sequence, 174.4 MiB once warm and 51.7 MiB after 60.6 s idle. A subsequent cold restart peaked at 211.4 MiB. Windows private working set was 8.7 MiB at rest and 97.0 MiB warm. A prior run following Telegram activity reached 257.2 MiB total working set, then 85.5 MiB after unloading. Figures exclude Chrome and Telegram themselves and sampling can miss brief spikes.
- DOM and accessibility checks are best effort. Automatic handoff can precede confirmation. An overlay does not stop audio. Private messages, bot chats, groups and unknown interfaces are out of scope. Bare media cannot be classified. Browser guards require a new navigation or reload on already open tabs.
- A repeat attempt to isolate the final build’s active-channel footprint did not confirm Telegram in the foreground. Do not treat the final synthetic series as a measurement with a confirmed channel in focus.
