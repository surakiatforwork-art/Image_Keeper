# Keeper v1.5.2 — Branch merge and deep link reliability

## Scope
- Keeper only; CVS and GhostShift unchanged.
- Phase 1 pending navigation; Phase 2 explicit missing-branch creation using the existing addBranch endpoint.
- Phase 3 four-step branch merge: search and compare, read-only image viewer, choose fields/profile, review and authorize.
- Phase 4 stages byte-identical main/thumbnail files under the new identity, verifies SHA-256, then commits Room rows in a transaction. IDs, capture dates, notes, routeAtCapture and custom tags are kept; derived branch tags are regenerated. Room migration 5→6 adds only a local receipt/profile state table.
- Phase 5 server merge uses a single Sheets API batch containing three identity/name cell updates, one retired-row deletion and a durable receipt in a hidden _Keeper_Merge_Log_v1 tab. ScriptLock serializes app mutations. A repeated identical operationId returns the prior receipt; retired keys cannot be re-added via addBranch. No automatic merge based on suggestions.
- Phase 6 recovery: a private AtomicFile journal records candidate file paths before staging. On retry/sync, only files that are not referenced by any photo row and are within owned photo roots are eligible for cleanup. A server receipt is replayed during branch sync if the remote commit succeeded but local work failed. A failed or missing original prevents remote commit. Profile copies are separately retried; retired profile originals retained as recovery copies.

## Deployment gate — do not enable against production before acceptance
1. Back up the Keeper spreadsheet and each device's images. Test on a separate copy of the Sheet.
2. In the Apps Script project for Keeper only, enable the Advanced Google Sheets service (Sheets API v4; if using a standard Cloud project, enable Sheets API there too).
3. From v1.5.3, set a private six-digit ASCII PIN (leading zero allowed) in Script Properties under KEEPER_MERGE_TOKEN. Do not embed it in the APK, repository, Sheet, URLs, or log output. Five wrong requests within five minutes pause merges for all callers for five minutes (shared persistent KEEPER_MERGE_PIN_LIMIT_V1 state). The administrator may delete that state property to reset the lockout. The previous 32-character authorization is no longer accepted; update all clients. A PIN is weaker than a high-entropy secret; share it only with trusted users.
4. Deploy the revised Code.gs to the isolated test web app first, authorize Sheets API access, use the test URL in the isolated QA install.
5. Confirm create, duplicate, merge, repeated request and sync on two QA installations. Inspect the branch data and hidden receipt tab. Keep the ledger: deleting it removes recovery/retired-identity history.
6. Upgrade all Keeper installations using this Sheet to v1.5.3 or newer before enabling PIN-authorized production merge. Clients older than v1.5.2 ignore merge receipts and can retain retired local folders. Enter the shared PIN when confirming a merge; it is not saved on the device.
7. Avoid direct concurrent edits to the source Sheet during merge. ScriptLock only coordinates calls through this script, not manual edits or other scripts.

## Limitations and recovery
- Google Sheets and local Room are separate stores; there is no cross-device distributed transaction. If server commit succeeds and the device loses connectivity/process, sync replays the receipt. Originals remain referenced until the local transaction commits.
- The API changes are not deployed as part of local QA. Production writes require explicit acceptance and deployment. The merge key is intentionally not generated or configured here.
- Images themselves are not synchronized between phones; each upgraded phone applies the receipt to its own local photos during branch sync. A conflicting independently created local target is blocked rather than silently merged.
- A retired CVS identity cannot be re-created in Keeper via the new backend. CVS mappings are not rewritten; use the corrected store identity.
- Real-device visual testing and isolated live Apps Script deployment remain separate acceptance gates. QA must never use production for mutation tests.
