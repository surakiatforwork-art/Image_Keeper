# CVS store context v1
- CVS invokes Android ACTION_VIEW on explicit package (browser intent URI).
- Keeper: imagekeeper://branch?v=1&source=phantom-cvs&requestId=<uuid>&account=7-ELEVEN&branchCode=00497&shopName=<encoded>
- GhostShift: ghostshift://branch?v=1&source=sme-cvs&requestId=<uuid>&account=7-ELEVEN&branchCode=00497&shopName=<encoded>
- URL-encode every value; source phantom-cvs or sme-cvs. Generate one UUID per explicit GhostShift action; reuse on retry. Never send credentials.
- Keeper finds exact existing account+code; optional requestId for legacy compatibility. A missing branch with a valid CVS shopName opens a confirmation dialog. Only an explicit Create action calls the existing addBranch API, writes to the configured Keeper Sheet and opens the resulting local branch. Cancel makes no changes. A duplicate response reuses the existing branch; errors keep the dialog with Retry. Invalid or missing names retain the navigation-only behavior.
- Keeper retains the latest pending link while navigation/lifecycle/UI is not ready, including protected work. It waits for a safe screen without interrupting edits or capture, and acknowledges the link only after the exact branch route is active and resumed. A newer link supersedes an older pending link.
- GhostShift requires requestId, accepts only the two CVS source labels, atomically inserts an empty IN/OUT pair and receipt. Duplicate request is a no-op even after deletion; distinct IDs allow new work. Queues while existing camera/dialog/settings screen is open.
- Source is a descriptive label, not authentication. External links cannot capture, export, delete, change timers or update CVS. Use explicit package for dispatch.
- No new buttons; existing manual workflows remain.
