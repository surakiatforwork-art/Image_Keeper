# Keeper ecosystem preparation — 2026-12-10
Baseline: v1.4.17 stable e9c6e86, separate worktree Keeper_Ecosystem_Prep, feature/keeper-ecosystem-prep. Do not modify CVS code or data as part of this pass.

## Read-only audit
- CVS PHANToM DB_GBKK4, DB_GBKK2, SME_CVS20 and SME CVS CVSE20 inspected, columns F:H (account, number, account_name).
- DB_GBKK2: 318 7-ELEVEN codes; SME_CVS20 and CVSE20: 176 each. Every observed 7-ELEVEN code is 5 digits. Preserve text, never parse as number or truncate. DB_GBKK4 has no 7-ELEVEN in this sample.
- Both CVS projects allow CJ MORE, and DB_GBKK4 confirms CJ MORE / 730 / Tha It (Thai name from sheet).
- Keeper live GBKK4_List: 1,106 populated branch rows. 45 CJ legacy rows; 344 short 7-ELEVEN codes including one all-zero test branch (exclude from automatic padding). 343 real short numeric codes to pad, subject to final recheck. One canonical collision CJ + CJ MORE / 730. 566 Keeper rows match the four sampled CVS tabs after normalization (not a claim that other stores are invalid).
- Other account variants exist (MINI BIG C vs BIGCMINI, LOTUS GO FRESH vs LOTUS'S GO FRESH, TOPS vs TOPS DAILY). No automatic merge of these without verifying intended identity.
- ADB presently only unauthorized emulator. Production app and sheet untouched.

## Phase gates
1. Pure identity and tag policy plus dry-run planner and unit tests. Canonical key account + branchCode, confirmed aliases only. Keep code 0 / all-zero unchanged. Derived tag format: branchCode space shopName, using current CVS-compatible identity. Proposed display format, not yet writing production metadata.
2. Implement and test atomic local migration: snapshot branch/photo IDs and path counts; canonical keys; merge confirmed equivalent branch rows only, never delete photo IDs or move files; preserve any non-derived historical tags separately; reconcile capture queue and remembered branch; keep old backup import compatible and check duplicate IDs/CRC. Resolve legacy CJ 730 display name from CVS. Verify that name changes refresh tag.
3. Implement Apps Script canonical lookup and text writes; test old clients and new clients; deploy before production sheet changes. Preserve other accounts, unrecognized codes and sheet layout. No update to CVS data by this pass.
4. Back up live Keeper sheet, device data (user export), verify backup/restore, and dry-run exact current rows; write only verified changes, no loss of branch data. Confirm conflict policy before applying any additional collisions.
5. Isolated device migration and camera/backup smoke; compare photo count, IDs, paths and byte hashes; only then release new stable. Keep 1.4.17 as checkpoint.

## Phase 2 evidence
- Room v2 to v3 transactional migration canonicalizes confirmed identities, preserves IDs, paths, file bytes, notes, dates and custom tags; confirmed CJ 730 merge only; unexpected conflicts fail closed. Legacy queue payload/source path remains unchanged until drain validates the original path and saves canonical identity. Legacy restore canonicalizes archive identities without changing the CRC/duplicate checks. Current generated tags refresh on branch rename; remembered branch resolves canonical key.
- Build and 78 JVM tests PASS; isolated com.branchphotovault.backupqa on V2408A physical device 6/6 instrumentation PASS (keeper-phase2-device-final.log), including v1/v2 migration, file byte checks, CJ merge, tags, legacy capture source paths, backup restore and duplicate protection. QA activity launched successfully. Production app and sheet untouched. Phase 3 remains required before new clients can safely write canonical keys to live Apps Script; Phase 4 needs backup and collision review; Phase 5 release gated on full checks. Other account aliases not merged.

## Phase 3 evidence
- Apps Script identity protocol v2: health advertises identityVersion 2; unversioned GET retains raw identity keys; explicit v2 GET canonicalizes and consolidates confirmed aliases without writing to the sheet. Add and rename use canonical lookups, duplicate add returns version-appropriate key, ambiguous rename rejected until sheet cleanup. New branch codes are formatted Plain text before write, lock held through flush. Template includes 00056 and CJ MORE examples. Retrofit opts into v2. Both Node mock suites PASS, 78 JVM tests PASS, isolated device 6/6 PASS (keeper-phase3-device.log). User will deploy Code.gs manually; live deployment not yet verified and no production sheet writes or stable release performed. Before Phase 4, verify health and legacy/v2 snapshots, back up device and sheet, and coordinate client upgrade before changing existing raw keys. Until the upgrade do not normalize existing sheet rows. Other account aliases and zero-only codes unchanged.
