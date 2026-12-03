# POS test coverage

Run `gradle test` with the Java 21 toolchain. The automated suite uses temporary workbook, sales-report CSV, and SQLite files and needs no display, printer, or network after dependencies are cached.

| Test class | Acceptance criteria exercised |
| --- | --- |
| `XlsxCatalogLoaderTest` | CAT-XLSX-002–005; POS-CAT-002–005 |
| `SaleTotalsTest` | POS-SALE-003 (positive quantity), POS-SALE-004 |
| `SaleServiceTest` | POS-SALE-002, POS-SALE-003, POS-SALE-004, POS-SALE-005 (including injected SQLite save failure and subsequent edit), POS-SALE-006, POS-HIST-001 (empty sale) |
| `PosRepositoryTest` | POS-SALE-005, POS-SALE-006, POS-STASH-001, POS-STASH-002 (data), POS-STASH-003 (data), POS-HIST-001, POS-HIST-002, POS-HIST-003, POS-HIST-006 (deletion data) |
| `SalesStatisticsTest` | POS-SALE-006, POS-HIST-006 (statistical effect), POS-STAT-001, POS-STAT-002, POS-STAT-003, POS-STAT-004 (data) |
| `ReceiptFormatterTest` | POS-HIST-003, POS-HIST-004, POS-STAT-004 |
| `PosUiRefreshTest` | POS-UI-001–002 (screen structure), POS-UI-005–010 (selection, no-selection feedback, and declined stash deletion), POS-UI-011–013 (summary display and invalid-range actions), POS-UI-014–015 (settings structure and disabled removal) |
| `SixDigitEntryTest` | SDE-02–08 (exact full lookup, unique last-six-character lookup including `01-5KG` and `09028W`, exact case, length boundaries, active/completed persistence, report barcode, ambiguous sample suffix, no catalog, and write-failure retry) |
| `PosUiRefreshTest` backup-entry cases | SDE-01–10 except native failed-workbook replacement (mode defaults and character cues, input clearing, loaded-catalog entry/feedback/refocus, no-catalog gating, save-failure retry, and rendered toggle position, size, selected color, and minimum-width fit) |

## Manual checks required

Use a desktop session with a local printer or a test printer queue:

- **POS-CAT-001, POS-CAT-004, POS-CAT-006:** Check file picker, disabled checkout before a usable catalog, failed replacement preserving a previous catalog, and visible source/status/count/diagnostics.
- **POS-SALE-001, POS-SALE-003, POS-SALE-004, POS-SALE-005:** Scan with a keyboard-style device and no mouse; confirm focus returns after actions, manual quantity editing remains possible, displayed lines/totals agree with service data, and restart recovers a sale without the original workbook.
- **POS-STASH-002, POS-STASH-003:** Check the list displays identifying details and a rejected resume explains how to clear a nonempty active sale.
- **POS-HIST-001, POS-HIST-003, POS-HIST-005, POS-HIST-006:** Check review before completion, history detail screen, warning/decline/confirm deletion flow, local printing and reprinting, and printer cancellation/failure feedback without a duplicate sale.
- **POS-STAT-001, POS-STAT-002, POS-STAT-003, POS-STAT-005:** Check displayed figures and rankings, date range feedback, and printing/cancellation/failure feedback for the cumulative summary.
- **POS-DEPLOY-001, POS-DEPLOY-002, POS-DEPLOY-003:** Compile and launch the JavaFX app; build and launch its jlink/jpackage image or installer on a clean offline machine without separate Java or database services; verify product lookup, recovery, history, statistics, receipts, and local printing there.

## Manual JavaFX UI refresh checklist

The focused JavaFX test class covers structure and selected action paths. The 820 × 560 screenshot check covers all five tabs in their captured states. Positive Resume and Print paths, checkout scanning, History and Settings confirmations, printer dialogs, and populated or error states at minimum size still need the manual checks below.

Use a desktop session, at least two stashes and two completed sales, and a local or test printer queue. Check each action with the window at both its usual size and its supported 820 × 560 minimum.

- **POS-UI-001, POS-UI-002, POS-UI-016:** Visit all five tabs. Check their headings, field labels, filter/content/action order, readable status and error text, and consistent action emphasis. Narrow the window to its minimum; every toolbar control must remain visible and usable without overlap or horizontal clipping.
- **POS-UI-003, POS-UI-004:** Load the sample product workbook and check the compact filename and usable count, then inspect the full path on demand. Scan a known barcode, repeat it, and scan an unknown barcode using only the scanner or keyboard. Check that success and failure feedback remains visible after scan focus returns. Try invalid manual quantity input and verify readable feedback. Confirm that Complete sale is visually primary and Cancel sale is a separate action.
- **POS-UI-005, POS-UI-006, POS-UI-007:** In Stashed sales, highlight one row and check its preview. Check a different row's box and verify Resume selected still resumes the highlighted row. Hide the highlighted row with search; verify preview and actionable selection clear and Resume selected reports that a row is needed. Check multiple rows, hide one, and verify the checked count includes it. Confirm Delete selected names the checked scope and Delete all names the complete scope; decline each confirmation and verify no stash changes. Then test a confirmed deletion.
- **POS-UI-008, POS-UI-009, POS-UI-010:** In History, highlight a row and check its preview heading. Check a different receipt's box and verify Print receipt still prints the highlighted preview. Hide the highlighted row using search or dates; verify preview and actionable selection clear and Print receipt starts no job. Check multiple rows, hide one, and verify the checked count includes it. Confirm Delete selected and Delete all are separate and their warnings describe the correct scope and effect on statistics; decline before testing a confirmed deletion.
- **POS-UI-011, POS-UI-012, POS-UI-013:** Check transaction count, pre-GST revenue, GST, and total above the item table for a period with sales. Select a valid period with no sales and check zero totals, explanatory empty state, and available Print and Export actions. Check Today, All transactions, and open-ended bounds, ensuring the period description follows them. Reverse the bounded dates and check an inline error and that neither Print nor Export opens a dialog; correct a date and check recovery.
- **POS-UI-014, POS-UI-015:** In Settings, check the add field and Add above the list. Try blank and duplicate names, then add a unique method. With no selection, check the Remove explanation. Select a method, decline its named removal confirmation, then confirm and check the list. Reduce the list to one method and verify Remove is disabled with an explanation; check historical receipts still show saved method names.

The suite does not inject a process crash during a database commit; it tests rollback after a failed active-state rewrite and persisted state after a new repository instance. Printer hardware outcomes and installer behavior require the manual checks above.

## Last-six-character backup entry manual check

The loaded-catalog UI test uses a controlled catalog fixture because the native workbook picker has no deterministic file-selection hook. The service test also loads the supplied workbook and checks `01-5KG` and `09028W`. In a desktop session, load the sample workbook, then choose a second workbook that fails validation or cannot be read. Confirm the earlier usable catalog still resolves both complete barcodes and unique last-six-character entries, while `000098` remains ambiguous. Also verify the file picker updates its filename/count/status only after a successful replacement.

For **SDE-10**, view Checkout at its usual size and at the 820 × 560 minimum. Toggle Last 6 characters repeatedly and confirm it stays immediately beside the input, never changes displayed size or shifts the row, and remains readable, clearly selected, and usable without clipping. Compare its typography, spacing, corners, and colors with other application controls.

## History receipt preview and Excel report

`HistoryReceiptPreviewTest` exercises HIST-PREVIEW-001–005 in a live JavaFX stage: initial empty state, selected receipt height at default and 820 × 560 sizes, divider and window resizing, long receipt scrolling, reachable PayNow QR, and highlight/filter/checkbox behavior. QR renderer failure has no deterministic public injection point; check its visible error and retry state manually with a controlled QR generation failure if that path changes.

`SalesReportXlsxTest` exercises the file-writer portions of EXCEL-BARCODE-001–007: it opens the ZIP/XML workbook, checks exact typed barcode and other text cells, numeric values, column width, CSV parity, empty reports, and write-failure retry. The file chooser is a separate manual check: confirm XLSX is the default, CSV remains selectable, the chosen extension and file contents agree, cancellation writes nothing, and a reversed date range reports an error before either file chooser can save. Open the XLSX in Excel to confirm all example barcodes are visible in full without changing cell format.
