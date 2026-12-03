# Warehouse sale point of sale specification

## Purpose and scope

An offline Java desktop application lets a cashier load a local product workbook, scan and edit a sale, recover or stash unfinished work, complete sales, print receipts, inspect and correct history, and review and print sales statistics. This is one integrated feature because each workflow shares the same catalog and local transaction data.

**Sources:** [PLAN.md](../../PLAN.md) (product setup and required features 1–7), [technical design requirements](../tech_design_requirements.md), [sample workbook](../../Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx), and [workbook-only catalog specification](catalog-xlsx-source.md). Criterion source tags below refer to these documents as `PLAN`, `TECH`, `SAMPLE`, and `CATALOG`.

**Technical constraints:** Java 21, JavaFX UI, SQLite through a bundled JDBC driver, application entry point `com.warehousesale.pos.PosApplication`, Java package `com.warehousesale.pos`, source under `src/main/java`, and tests under `src/test/java`. Gradle must compile and run the application. A distributable installer must be buildable using `jlink` and `jpackage`, with a bundled runtime and no network, external database, or separately installed Java requirement. Avoid a browser engine, web server, cloud service, and unrelated dependencies. [TECH: Application and deployment; parent orchestrator's Java 21/package/build decision]

## Decisions and requirement interpretation

- **Tax:** Apply 9% GST to the whole sale subtotal. Other workbook columns do not change this rule. [PLAN: Product input file format, current transaction; TECH: Product input and checkout]
- **Currency:** Prices and totals use decimal arithmetic. A valid source price is a nonnegative decimal amount with no more than two fractional digits; unit and line prices are stored/displayed in two decimal places. Sum exact line totals, then round `subtotal × 0.09` once to two decimal places using `HALF_UP`; final total is subtotal plus rounded GST. Statistics sum the saved monetary values from completed transactions. [PLAN: Build and edit the active transaction; TECH: Product input and checkout; decision to make the required single rounding policy testable]
- **Catalog errors:** Missing required headers or no usable product prevents checkout. A `Summary Data` row with blank `Product Short Name` or `Product Barcode`, or missing, malformed, negative, or overprecision `Price`, is skipped and reported with its worksheet row number and reason. Valid rows remain available. For duplicate usable barcodes, keep the first valid row and skip/report later rows so scans are deterministic. [PLAN: Start a sale and load products; TECH: Product input and checkout; CATALOG: CAT-XLSX-004/005]
- **Barcode identity:** Barcodes are exact text values, preserving leading zeros and suffixes. An empty scan is ignored. Repeated scans of a barcode use one active line. Historical per-item totals group by barcode; a sale still retains the name and price actually sold. [PLAN: Product input file format, current transaction, statistics; TECH: Local data and recovery]
- **Dates:** Date ranges are inclusive of both selected dates in the computer's local time zone. A range ending before its start is invalid. The displayed average sales per day is total sales including GST divided by the count of calendar days in the selected range, including days with no sales, rounded to two decimals with `HALF_UP`. Completed sales are assigned by their saved completion time. [PLAN: Sales statistics; decision to make date and average semantics testable]
- **Existing active sale on resume:** Loading a stash must never silently replace a nonempty active sale. The cashier must first complete, cancel, or stash the active sale. [PLAN: Stashed transactions, recovery; TECH: Local data and recovery]

## Product setup and startup

**Inputs:** a locally selected `.xlsx` workbook and keyboard-style barcode input. **Outputs:** load status, row diagnostics, and a barcode lookup catalog. The selected file is for the current sale session; historical records remain independent of future catalog edits.

| ID | Acceptance criterion | Source |
| --- | --- | --- |
| POS-CAT-001 | The startup UI offers a local file picker. Before a usable file is loaded, barcode input and sale completion are disabled. | PLAN: Required features 1; TECH: Product input and checkout |
| POS-CAT-002 | The `Summary Data` worksheet of the selected `.xlsx` workbook supplies product rows. `Product Barcode`, `Product Short Name`, and `Price` are matched by header name, not fixed column order; the header is excluded as a product. Other sheets and columns are ignored for checkout. Product CSV cannot be loaded as a catalog. | PLAN: Product input file format; TECH: Product input and checkout; SAMPLE: header; CATALOG: CAT-XLSX-001/002 |
| POS-CAT-003 | A text barcode such as `030985021004` or `6970541709028B` remains exact, including leading zeros and suffixes. A different scan value does not match it. | PLAN: Product input file format; TECH: Product input and checkout; SAMPLE: text cells; CATALOG: CAT-XLSX-003 |
| POS-CAT-004 | Loading reports an unreadable or corrupt workbook, missing `Summary Data`, or missing required headers and leaves checkout disabled unless a usable catalog is already loaded. A failed replacement does not discard an already usable catalog. | PLAN: Required features 1; TECH: Product input and checkout; CATALOG: CAT-XLSX-005 |
| POS-CAT-005 | Every unusable worksheet row and later duplicate barcode is excluded from lookup and reported with its worksheet row number and reason; valid rows can still be scanned. A workbook with zero usable products leaves checkout disabled. | PLAN: Required features 1; TECH: Product input and checkout; CATALOG: CAT-XLSX-004/005 |
| POS-CAT-006 | The UI clearly shows the loaded source and whether loading succeeded, including the count of usable products and any row diagnostics. | PLAN: Required features 1 |

## Active checkout and recovery

**Inputs:** scan values, positive integer quantity edits, and remove/cancel actions. **Outputs:** live item lines and totals plus a durable unfinished sale.

| ID | Acceptance criterion | Source |
| --- | --- | --- |
| POS-SALE-001 | On the checkout screen, a keyboard-style scanner's completed barcode input adds a matching product with quantity 1 without mouse use. The scan input is ready again after a scan and after routine checkout actions, while manual edits remain possible. | PLAN: Current transaction, Required features 2; TECH: Product input and checkout |
| POS-SALE-002 | A repeated scan of the same barcode increments that line by 1; a different barcode creates another line. An unmatched scan shows a clear message and changes neither lines nor totals. | PLAN: Required features 2 |
| POS-SALE-003 | Each active line shows name, barcode, unit price, positive integer quantity, and `quantity × unit price` line total. A valid manual quantity replacement updates the line; removing the line removes it from the sale. Zero, negative, fractional, blank, and nonnumeric quantity entries are rejected without altering the saved quantity. | PLAN: Current transaction, Required features 2; quantity boundary decision |
| POS-SALE-004 | After every accepted scan, quantity change, or removal, the displayed subtotal equals the sum of line totals, GST is 9% of that subtotal under the stated rounding policy, and payable total equals subtotal plus GST. An empty sale shows zero for all three. | PLAN: Required features 2; TECH: Product input and checkout |
| POS-SALE-005 | Every accepted active-line change is persisted locally. After an unexpected shutdown or normal restart, the same unfinished lines, quantities, unit prices, and totals reappear, even if the original source file has changed or is temporarily unavailable. Further scans require a usable catalog. | PLAN: Recovery, Required features 3; TECH: Local data and recovery |
| POS-SALE-006 | Cancel clears only the active sale and its recovery state; it creates no completed transaction and makes no contribution to statistics. | PLAN: Required features 4 and 6; TECH: Local data and recovery |

## Stashed sales

**Inputs:** stash, resume, and delete choices. **Outputs:** a list of durable stashes, each separate from the active and completed sales.

| ID | Acceptance criterion | Source |
| --- | --- | --- |
| POS-STASH-001 | Stashing a nonempty active sale saves its lines and totals as a separate unfinished sale and leaves an empty active sale available for another customer. The stash is still present after restart. | PLAN: Stashed transactions, Required features 3; TECH: Local data and recovery |
| POS-STASH-002 | A search bar at the top of the stash page filters entries by the displayed short stash number or full identifier, ignoring case. Each list entry shows only the stash number and creation date/time in `dd/MM/yyyy HH:mm:ss` format, without item count or total. Clicking an entry highlights it and shows its saved items and totals in the right half of a split view using the receipt layout with a stash reference. Resume selected uses the currently visible highlighted stash when the active sale is empty; it restores its lines and quantities for scanning or editing and removes it from the stash list as an active sale. Filtering out the highlighted stash clears the actionable selection. | PLAN: Required features 3; POS-UI-005 |
| POS-STASH-003 | If the active sale is nonempty, a resume attempt does not overwrite it and explains that it must first be completed, cancelled, or stashed. Deleting stashes never records a completed sale. | PLAN: Required features 3; TECH: Local data and recovery; existing-active-sale decision |
| POS-STASH-004 | Each stash has a checkbox in the leftmost position only for deletion. Resume selected with no visible highlighted stash reports an error and leaves all stashes unchanged, regardless of checkbox state. The cashier can check multiple stashes and Delete selected removes all checked stashes in one action, including checked stashes hidden by the current search; checks persist while searching and a visible checked count includes hidden checks. The cashier can use an `×` beside one entry for quick deletion or a separate Delete all action for all stashes, including filtered-out entries. Clicking a row to preview it does not add it to the checked set. Every delete action requests confirmation first; declining leaves every stash intact. A confirmed batch delete removes its checked stashes together. | PLAN: Stashed transactions, Required features 3; POS-UI-005–POS-UI-007 |

## Completion, history, and receipts

**Inputs:** confirmation of an active sale, history selection, deletion confirmation, and a local printer selection. **Outputs:** immutable completed-sale details, receipts, or print error feedback.

| ID | Acceptance criterion | Source |
| --- | --- | --- |
| POS-HIST-001 | Completion requires a choice from configured payment methods. The final confirmation displays that choice and asks whether to close the transaction. Confirming a nonempty sale saves exactly one completed transaction with completion date/time, payment method, item details, subtotal, GST, and total; it then clears the active sale. An empty sale cannot be completed. | PLAN: Required features 4; TECH: Local data and recovery |
| POS-HIST-002 | Completion and active-state clearing are consistent after interruption: restarting cannot expose a completed sale as an active sale or create duplicate completed sales. | PLAN: Required features 4; TECH: Local data and recovery |
| POS-HIST-003 | History lists all remaining completed transactions on the left by saved `R-ddMMyyyy-XXXXXXXX` receipt number and completion date/time in `dd/MM/yyyy HH:mm:ss` format, without item count or total. Clicking one highlights it and shows its saved receipt under a preview heading in the right half of the page; later workbook changes do not change saved sale values. Receipt-number search is case insensitive and matches the displayed number. Optional start and end dates filter inclusively by local completion date; a reversed range shows an inline error. Clear dates resets both dates, retains receipt-number search and checked receipts, and reapplies the filter. Filtering out the highlighted receipt clears its actionable selection. The counter starts at `00000000` each local completion date, never reuses a number after deletion, and assigns legacy sales in completion order. | PLAN: Required features 5; TECH: Local data and recovery; current user request |
| POS-HIST-004 | A compact, 32-character-wide receipt for a new or selected historical sale shows nonblank configured company name at the top and nonblank GST registration number below it, then its saved `R-ddMMyyyy-XXXXXXXX` receipt number and completion date/time in `dd/MM/yyyy HH:mm:ss` on separate lines. Long settings wrap within the receipt width. Reprints use current company and GST settings; saved item and payment details remain unchanged. `S#` identifies a stash preview and retains its existing header. Each saved item's name, quantity × unit price, and right-aligned line total follow, then right-aligned subtotal before GST, 9% GST, final total, and saved payment method. It has no thank-you message. | PLAN: Required features 4–5; TECH: Printing; current user request |
| POS-PAY-001 | Settings lists locally stored payment methods and starts with Cash, Credit/Debit Card, Paynow QR, and NETS for a new database. Adding a blank or case-insensitive duplicate name fails. The last remaining method cannot be removed. Removing a method does not change saved sales or receipts. | PLAN: Required features 4; TECH: Local data and recovery |
| POS-PAY-002 | Checkout shows one radio button per configured payment method in a bounded scroll area. Exactly one can be selected, and OK remains disabled until selection. Cancel leaves the active sale unchanged. The selected saved name appears in final confirmation. | Current user request |
| POS-SET-001 | Settings provides separate company-name and GST-registration-number sections, each with its own save action. Values persist across restart; blank values omit their receipt header lines. | Current user request |
| POS-HIST-005 | The cashier can print a receipt through JavaFX's local printer path. History printing uses the currently visible highlighted sale shown in the receipt preview; with no highlighted sale, it reports an error without printing, regardless of checked receipts. Checking or unchecking receipts does not change the print target. If the printer is unavailable, printing is cancelled, or the job fails, the sale remains saved exactly once; the UI reports the print outcome and history permits reprinting. No network is needed. | PLAN: Required features 4–5; TECH: Printing; POS-UI-008–POS-UI-009 |
| POS-HIST-006 | Each history entry has a leftmost checkbox only for deletion and a quick-delete `×`. Checks persist while filtering, and a visible checked count includes hidden checks. Delete selected removes all checked sales, including filtered-out entries; a separate Delete all removes all sales, regardless of filters. Every deletion requires a warning and explicit confirmation. Declining leaves all sales intact; confirming removes the chosen sales together from history, statistics, and cumulative summaries. | PLAN: Required features 5–6; TECH: Local data and recovery; POS-UI-009–POS-UI-010 |

## Statistics and cumulative summary

**Inputs:** remaining completed sales and, for range figures, selected local start/end dates. **Outputs:** dashboard totals, item rankings, and a printable cumulative report.

| ID | Acceptance criterion | Source |
| --- | --- | --- |
| POS-STAT-001 | The Summary page shows completed transaction count, total revenue before GST, GST collected, and total amount collected as prominent figures above the item table. With no matching sales all are zero and an explanatory empty state appears. Cancelled, active, stashed, and deleted sales contribute nothing. | PLAN: Required features 6; TECH: Local data and recovery; POS-UI-011–POS-UI-012 |
| POS-STAT-002 | For each sold barcode in the selected period, the item table shows product name, total quantity, and summed pre-GST line revenue. The cashier can sort the table by any of these columns. | PLAN: Sales statistics, Required features 6; barcode-identity decision |
| POS-STAT-003 | Optional start and end dates filter completed sales inclusively by local completion date. Either date can be empty for an open-ended range. An invalid reversed range is reported without displaying misleading totals; a valid range with no sales shows zero. | PLAN: Sales statistics, Required features 6; date decision |
| POS-STAT-004 | The Summary page uses optional inclusive start and end dates; Today sets both to the current local date and All transactions clears both. It shows total payable revenue and an item table for that period, sortable by product name, quantity, or before-GST revenue. A reversed range shows an error. The printable report covers the same period, includes generation time, transaction count, item quantities and revenue, subtotal, GST, and total, and uses the receipt's 32-character layout and separators. | PLAN: Required features 6–7; TECH: Printing |
| POS-STAT-005 | Before printing, a confirmation names the selected date range. The cashier can print the period summary with JavaFX printing using a local printer while offline. A cancelled or failed print leaves sales and statistics unchanged and reports the print outcome. | PLAN: Required features 7; TECH: Printing |

## Build and offline deployment

| ID | Acceptance criterion | Source |
| --- | --- | --- |
| POS-DEPLOY-001 | Gradle can compile the Java 21 JavaFX desktop application from `src/main/java` and launch it through plain `com.warehousesale.pos.PosLauncher`, which delegates to JavaFX `com.warehousesale.pos.PosApplication`. | TECH: Application and deployment; user request; parent orchestrator's package/build decision |
| POS-DEPLOY-002 | The project provides build paths for a `jlink` runtime and `jpackage` installer. An installed build launches without separately installed Java, SQLite, an internet connection, or a database server. | TECH: Application and deployment; user request |
| POS-DEPLOY-003 | Product lookup, transaction recovery, history, statistics, receipt generation, and local printing work with network access unavailable. | PLAN: App purpose; TECH: Application and deployment, Printing |

## Exclusions and open decisions

- Stock decrementing or stock limits, SKU/category filtering, tax variations based on workbook metadata, refunds, payment processing, user accounts, networking, and cloud synchronization are outside the stated scope. [PLAN: Product input file format and required features; TECH: Application and deployment]
- Printer hardware, operating-system printer drivers, and installer signing are external prerequisites. The app must handle unavailable printers as specified above. [TECH: Printing and deployment]
- No material source conflict remains unresolved after applying the PLAN's explicit fixed 9% rule and the decisions above. The requirements do not prescribe a specific display currency symbol or a particular Windows installer format. [PLAN; TECH]

## Requirement changes

- 2026-12-01: POS-STASH-002/004 and POS-HIST-003/005/006 now use the highlighted visible row for Resume and Print, while checkboxes are reserved for deletion and counted even when hidden. POS-STAT-001 moves the period totals above the item table. These changes follow the orchestrator's approved UI refresh and replace the previous checked-row Resume/Print and below-table totals instructions. See [POS desktop interface refresh](pos-ui-refresh.md). [UI DECISION]
- 2026-12-03: POS-CAT-002–005 and POS-HIST-003 now describe the supplied-format workbook instead of a product CSV, following the latest user request for workbook-only catalog input. CSV sales report export remains governed by its separate specification. [CATALOG: CAT-XLSX-001–008]
