# POS test coverage

Run `gradle test` with the Java 21 toolchain. The automated suite uses temporary CSV and SQLite files and needs no display, printer, or network after dependencies are cached.

| Test class | Acceptance criteria exercised |
| --- | --- |
| `CsvCatalogLoaderTest` | POS-CAT-002, POS-CAT-003, POS-CAT-004 (load failures), POS-CAT-005 |
| `SaleTotalsTest` | POS-SALE-003 (positive quantity), POS-SALE-004 |
| `SaleServiceTest` | POS-CAT-002 (Taxable ignored), POS-SALE-002, POS-SALE-003, POS-SALE-004, POS-SALE-005 (including injected SQLite save failure and subsequent edit), POS-SALE-006, POS-HIST-001 (empty sale) |
| `PosRepositoryTest` | POS-SALE-005, POS-SALE-006, POS-STASH-001, POS-STASH-002 (data), POS-STASH-003 (data), POS-HIST-001, POS-HIST-002, POS-HIST-003, POS-HIST-006 (deletion data) |
| `SalesStatisticsTest` | POS-SALE-006, POS-HIST-006 (statistical effect), POS-STAT-001, POS-STAT-002, POS-STAT-003, POS-STAT-004 (data) |
| `ReceiptFormatterTest` | POS-HIST-003, POS-HIST-004, POS-STAT-004 |

## Manual checks required

Use a desktop session with a local printer or a test printer queue:

- **POS-CAT-001, POS-CAT-004, POS-CAT-006:** Check file picker, disabled checkout before a usable catalog, failed replacement preserving a previous catalog, and visible source/status/count/diagnostics.
- **POS-SALE-001, POS-SALE-003, POS-SALE-004, POS-SALE-005:** Scan with a keyboard-style device and no mouse; confirm focus returns after actions, manual quantity editing remains possible, displayed lines/totals agree with service data, and restart recovers a sale without the original CSV.
- **POS-STASH-002, POS-STASH-003:** Check the list displays identifying details and a rejected resume explains how to clear a nonempty active sale.
- **POS-HIST-001, POS-HIST-003, POS-HIST-005, POS-HIST-006:** Check review before completion, history detail screen, warning/decline/confirm deletion flow, local printing and reprinting, and printer cancellation/failure feedback without a duplicate sale.
- **POS-STAT-001, POS-STAT-002, POS-STAT-003, POS-STAT-005:** Check displayed figures and rankings, date range feedback, and printing/cancellation/failure feedback for the cumulative summary.
- **POS-DEPLOY-001, POS-DEPLOY-002, POS-DEPLOY-003:** Compile and launch the JavaFX app; build and launch its jlink/jpackage image or installer on a clean offline machine without separate Java or database services; verify product lookup, recovery, history, statistics, receipts, and local printing there.

The suite does not inject a process crash during a database commit; it tests rollback after a failed active-state rewrite and persisted state after a new repository instance. Printer hardware outcomes and installer behavior require the manual checks above.
