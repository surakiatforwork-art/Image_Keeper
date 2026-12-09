# Keeper Backup Export — v1.4.17-beta.1

Scope: export of existing ZIP transfer format only. CJ and CJ MORE are equivalent for the later account migration, but **no migration, tag rewrite, database rewrite, or sheet change is included here**. Base: v1.4.16 (25851f7). Dedicated worktree so unrelated Rust/retouch experiments are not disturbed. Database version, application ID, existing restore format and signing key unchanged.

## Behavior
- Snapshot photo and branch metadata inside a Room transaction; release DB lock before writing. Read original full-resolution JPEG and original thumbnail; don't decode, recompress, re-tag or alter either.
- Validate source file size and metadata before opening output, check source file size/mtime during transfer, fail rather than silently skip. Manifest stays first, followed by two original image entries per photo; same v1 format and import limits. ZIP uses level 0 for JPEGs and fast compression for manifest. Buffer 256 KiB. Byte and full-photo progress at ~200 ms; 100% only after ZIP stream closes.
- User-started non-exported foreground data-sync service, API 26+, Android 14 type/permissions and Android 15 timeout handler. Continue during screen navigation and normal app switching. Settings re-observes state. Notification progress/cancel if permission granted. Prevent simultaneous exports and disable import UI while export active. Explicit confirmed cancel from settings or direct cancel notification.
- Cancel checks per chunk and cleans up only the newly created SAF document; if the provider refuses deletion, attempt truncation and tell the user to manually delete it. No source deletion. Completion/error status journaled. Forced app stop/process kill/reboot can interrupt; do not promise resume, and warn on next launch that the previous archive may be incomplete. No auto-delete after process death since archive might already have finished.
- No guarantee of fast cancellation while a storage provider is blocked inside a write/close. Cloud provider upload may outlast app-level successful close; use local storage and copy externally for migration backup.
- This is a snapshot of saved photo records when export starts; newly captured photos after that point are not included. Don't delete or edit original images during a migration backup. Verify ZIP entries, CRCs, metadata and restore readiness before changing tags/accounts.

## Verification, December 9 2026
- Debug Kotlin compile passed. Release assembly/lint passed.
- Five BackupZipWriter JVM tests and one TransferFilter test passed: exact bytes for full-size + thumbnail with v1 entry ordering and manifest; progress monotonicity; cancellation within a single image; missing/changed source rejection; output failure; benchmark.
- Synthetic JPEG fixture (24 photo pairs, 10,142,208 input bytes) PC benchmark: default compression 281.7717 ms / 10,118,911 bytes; level 0 25.4812 ms / 10,149,727 bytes. This measures ZIP writer only, not end-to-end Android or storage-provider performance.
- APK version 78 / 1.4.17-beta.1, package com.branchphotovault, signed with same cert as local v1.4.16 release. Three untracked retouch model assets were copied from v1.4.16 worktree and hash-checked so no unrelated features disappear; they are not included in the source commit.
- No authorized Android device: ADB emulator unauthorized. Actual foreground-service lifecycle, notification permission/cancel, SAF deletion behavior, UI/animation, backup/restore on real Android remain field-test gates. Do not install over or migrate production data until validated.
