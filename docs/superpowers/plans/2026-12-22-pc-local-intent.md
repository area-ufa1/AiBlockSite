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
- [ ] Write pc/intent self-tests calling Policy.Decide(string) and Model.Score(string). Run before implementation and observe missing definitions.
- [ ] Implement pc/intent/Policy.cs, Model.cs, Program.cs and build metadata. Reuse tokenization and 0.70 threshold with measured calibration. Handle one request at a time. Test original and controls, unknown language, limits and private fields. Commit only source.
### Task 2: Chrome and bridge
- [ ] Write pc/test/intent.test.js first. Confirm failure. Add pc/extension/src/intent.js, content guard, manifest entries, local block page and background hookup. Implement pc/intent/Bridge.cs for length-limited messages with origin and account restriction.
- [ ] Run npm.cmd --prefix pc test and end-to-end framing tests. Check off-host and draft rejection, stale replies, fallback rules, disabled category and unchanged Roblox before commit.
### Task 3: Desktop and installation
- [ ] Write negative desktop tests for unknown chat, group, bot, private UI, stale identity. Use pc/intent/Desktop.cs to restrict the reader to confirmed channel controls and their associated surface. Test without personal messages. Do not use a full-window snapshot.
- [ ] Add reversible install and explicit recovery in pc/intent. Preserve Chrome ID and rollback assets. Test isolated installation and desktop state transitions. Review all changes independently.
### Task 4: Acceptance
- [ ] Deploy locally, verify browser bridge and desktop within permission, measure working set and private memory of dedicated processes with repeated synthetic queries, observe actual worker shutdown after 60 seconds and retest. Document gaps and leave protection enabled.
