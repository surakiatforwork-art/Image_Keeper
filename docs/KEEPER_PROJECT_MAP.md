# Image Keeper project map

Audit baseline: 0ac59ad5fccfa18612d253c4650640fbf5ac1a5d (1.4.17-beta.2)
Worktree: C:/Project_winsurf/Keeper_No_Route
Branch: feature/keeper-no-route
Remote: https://github.com/surakiatforwork-art/Image_Keeper
Original Time_Keeper worktree has uncommitted Smart Shave work; never reset or overwrite it.

## Data flow

```mermaid
flowchart TD
  S[Google Sheet GBKK4_List] <--> G[Apps Script Code.gs]
  G <--> A[AppsScriptService / ApiDtos]
  A <--> R[BranchRepository]
  R <--> B[BranchDao / branches]
  B --> L[BranchQueryBuilder / BranchListViewModel]
  L --> U[BranchListScreen / AddBranchScreen]
  U --> P[BranchPreviewScreen / BranchPreviewViewModel]
  P --> C[KeeperCaptureController / persistent capture queue]
  C --> PR[PhotoRepository]
  P --> PR
  PR --> PD[PhotoDao / photos]
  PR --> FS[FileStorageManager / image files]
  PD --> T[PhotoTransfer / BackupZipReader / BackupZipWriter]
  FS --> T
  T --> Z[BackupExportService / ZIP]
```

## Source anchors
- App wiring: AppContainer.kt, MainActivity.kt, navigation/BranchPhotoVaultNavHost.kt.
- Room: data/local/AppDatabase.kt (v2, migration 1 to 2 adds capture jobs), BranchEntity.kt, PhotoEntity.kt, BranchDao.kt, PhotoDao.kt.
- Stable branch identity: account + branchCode; photo ID and file paths are independent of route.
- Remote: data/remote/AppsScriptService.kt, ApiDtos.kt; data/repository/BranchRepository.kt; google-apps-script/Code.gs; google-sheet-template/.
- Capture: ui/screens/BranchPreviewScreen.kt, ui/viewmodel/BranchPreviewViewModel.kt, data/repository/KeeperCaptureController.kt, PhotoRepository.kt.
- Backup: data/repository/PhotoTransfer.kt, BackupExportService.kt, BackupZipReader.kt, BackupZipWriter.kt; BackupRestoreRoundTripTest.kt.
- Release/update: app/build.gradle.kts, data/update/GithubReleaseUpdater.kt.

## Route removal
1. Remove unused UI, route mutation API, and all new route capture/sync writes.
2. Keep nullable legacy Room columns initially to preserve existing photo metadata and old ZIP compatibility; do not destructively migrate. Verify legacy imports and pending queue jobs.
3. Apps Script must accept three headers (account, branchCode, shopName) and ignore an optional legacy route column. Deploy and verify against actual endpoint before editing production sheet.
4. Backup the sheet, inspect for nonblank route or other data, then remove only verified route column. Never touch CVS sheets.
5. Build, unit tests, migration and backup round-trip, device smoke test; release only after gates pass. Do not publish test APK as stable.

## Status
- Worktree created and baseline verified; audit of core route references completed.
- Initial app and Apps Script source changes applied; legacy schema unchanged. Production sheet and deployed backend unchanged.
- Remaining: review legacy import metadata, clean obsolete internal parameters, run backend mock tests and Gradle/device QA; deploy and verify endpoint before sheet migration.
- Backend local mock test: `node google-apps-script/route-removal.test.cjs` PASS (three headers, optional fourth, reordered headers, required header rejection); git diff --check PASS.
- Gradle QA started: `gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline --console=plain`; process PID 6304, output `keeper-no-route-build.log`; read final KEEPER_BUILD_EXIT marker before advancing. No release or deployment yet.
- Initial Gradle build and 72 JVM tests PASS (0 failures/errors/skips, exit 0). Removed unused route parameters and server helpers; added DTO compatibility regression. Next isolated backupqa build and instrumentation compilation, then device tests. ADB currently lists only emulator-5580 unauthorized; do not install on production package.
- Isolated QA build PASS: 73 JVM tests, 0 failures/errors/skips, debug and instrumentation APKs compiled, KEEPER_QA_EXIT=0 (keeper-no-route-qa-build-2.log). First new DTO test failed due to missing KotlinJsonAdapterFactory in test only, fixed to match AppContainer. Local Apps Script mock still PASS. Device tests NOT run: ADB unauthorized. No production sheet or deployment edits.

- 2026-12-10: remote HEAD 7261010 verified; expanded Apps Script mock GET branches, POST addBranch, duplicate rejection, legacy route mutation rejection and preservation of old route values PASS on all three header layouts. ADB emulator-5580 still unauthorized. Instrumentation and live deployment remain blocked; production sheet unchanged.

- 2026-12-10: physical V2408A Android 15 ADB connected. Verified APK package com.branchphotovault.backupqa and test package before installing. Instrumentation OK (4 tests): CaptureMigrationTest, BackupRestoreRoundTripTest and two CaptureDataSafetyTest cases. Log keeper-no-route-device-qa.log. MainActivity cold launch OK; interactive camera smoke and deployed backend verification still pending. Production app and sheet untouched.

- 2026-12-10: user deployed Apps Script. Live health and branches PASS before and after route removal; 1106 branches, unique composite keys, no route field. Drive backup 1CjVncBweFmSpayCTnHB7rUiCIzx733DkR_G4h77NhsE verified identical A:D before deletion. Deleted only D (route), verified all A:C values unchanged against backup; 1106 records. Production sheet migration complete. Interactive camera smoke and stable release still pending.

- Branch identity follow-up: add flow checks local composite identity and handles server DUPLICATE_BRANCH via existing-folder dialog. Rename UI only edits shopName; new Apps Script renameBranch action under lock. Room refreshes photo names by exact account + branchCode in transactions without modifying photo IDs or paths, retains photo-backed branches absent from a sheet sync, and treats renamed metadata as equivalent in backup duplicate comparison. Local mock API tests PASS; QA build and unit tests PASS (keeper-rename-qa-build.log); physical V2408A isolated QA 5/5 PASS (keeper-rename-device-qa-2.log). Initial fault-injection test failed because DAO insertion entry point changed; adjusted injection to new transactional insertion and reran all 5. New rename API is NOT deployed; no live rename performed, no stable release or production data changes. Redeploy Code.gs and verify rename against a test branch before stable release; manual UI/camera smoke still pending.

- Stable 1.4.17 (code 80): deployed rename endpoint verified (invalid input rejected, nonexistent key rejected, existing test branch same-name write successful, all 1106 branch records unchanged). QA device opened 1106 branches and captured 1 local QA photo. Release build and lint passed; 73 JVM tests and prior 5/5 isolated instrumentation passed. Release APK package com.branchphotovault and signer SHA256 match installed production beta code 79; no production install performed. Stable release artifact SHA256 A565D8E26D402B5D44933260E0D909D8113224A336E924A9A19C9A49CA1BE3CA.
