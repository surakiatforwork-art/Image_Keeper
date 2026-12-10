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
