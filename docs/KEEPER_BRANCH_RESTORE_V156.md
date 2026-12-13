# Keeper v1.5.6 — Smart Branch Restore

- A retired identity is not the same as a normal duplicate. Add Branch returns the retirement operation and current merged target. Both manual add and CVS missing-branch flow expose the same restore dialog, open destination or explicitly create a new empty branch using the existing six-digit PIN.
- Restore uses the existing Script Properties PIN, lockout and Advanced Sheets API. The restored row and restore event are appended in one batch, with text codes (including leading zero). The existing _Keeper_Merge_Log_v1 ledger must never be deleted or manually rewritten.
- Protocol 3 returns ordered merge and restore events. A restore event has an operation ID, restored identity, retiring operation and merge-count position. Local replay markers fence historical merges before exposing the new identity. Intentional later merges use the restoration revision to reject stale clients and generate distinct operation IDs.
- Sync older than protocol 3 is blocked after the first restore, as are legacy branch mutations through the updated script. Upgrade all devices before restoring any branch. Older devices can still capture locally while offline, so sync them before using restored identities.
- The restored folder has no old photos. The retired avatar resets to the default; gallery bytes already merged to the destination are preserved. This is not an undo-merge operation.
- Backup safety: after a restore, transfer archives contain restoration markers and use transfer-v2. Import requires matching marker history on source and destination; old archives remain readable but cannot be imported into a mismatched generation. Sync both devices and export again. Keep historical archives for recovery. This conservative check applies to the entire archive even if the selected branch was unrelated.
- A lost restore response is recovered by sync: the server row and ledger are atomic. No retry should delete the ledger.

## Deployment
1. Back up Keeper Sheet and local images; verify the earlier merge was synced.
2. Upgrade all devices sharing this Sheet to Keeper 1.5.6 or later. Deploy updated google-apps-script/Code.gs under the existing web-app deployment. Keep the existing PIN and Sheets service. Test against a separate copy first.
3. Add a previously retired identity, verify both dialog choices, confirm restore with PIN, capture a new test photo and sync twice, then verify old images remain at their destination.
4. Sync a second upgraded device holding pre-restore photos and confirm replay moves only the old generation. Test later deliberate merge and restore of the same code.
5. Live Sheet and cross-device acceptance remain required before production. No live mutation is performed by the local tests.
