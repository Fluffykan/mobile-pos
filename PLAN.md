# Warehouse Sale Point of Sale Plan

## App purpose

Build an offline desktop point of sale application for a warehouse sale. A cashier selects a product Excel workbook in the format of `Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx`, then uses a barcode scanner to build each customer's transaction. The application shows item quantities and prices, calculates the amount payable including 9% Goods and Services Tax (GST), and lets the cashier complete the sale and print a receipt. It stores transactions locally so the cashier can recover interrupted work, manage stashed sales, review past transactions, and inspect sales statistics. The application must work without internet access, and all data must be stored locally.

## User requirements

### 1. Product setup and startup

- The cashier can select the source file containing products for the current sale. The application uses that file to match scanned barcode values to products.
- After a usable product workbook is selected, the checkout screen automatically focuses the barcode input so the cashier can start scanning immediately.
- Scanning and transaction processing are unavailable until a source file path has been selected.
- The source file is an Excel `.xlsx` workbook in the format described below. The application identifies product fields by header name and skips the header row.

#### Product input file format

The input format is illustrated by [`Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx`](Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx). The `Summary Data` worksheet has these checkout fields in its header row:

| Column | Meaning |
| --- | --- |
| `Product Short Name` | Item name shown at checkout and on the receipt. |
| `Price` | Unit selling price before GST, expressed as a decimal amount. |
| `Product Barcode` | Scan value used to find the item. Preserve text barcode values, including leading zeros and letter suffixes. |

Each subsequent `Summary Data` row represents one product. `Product Short Name`, `Price`, and `Product Barcode` are required for checkout; report rows where these values are missing or invalid. Other workbook columns and the `Basic Information` worksheet do not affect barcode matching, price, or the standard receipt. The current sale calculation applies 9% GST to the transaction subtotal, as specified below. Product CSV import is no longer supported; CSV sales report export remains available.

### 2. Current transaction

- Scanning a full barcode is the default way to add the matching product to the current transaction. Scanning the same barcode again increases that product's quantity without requiring the cashier to interact with the application window. A checkout toggle switches to a backup mode where the cashier enters the last six characters of a product barcode, including letters or punctuation where present. A unique match adds the product using its full barcode; an invalid, missing, or ambiguous match leaves the sale unchanged.
- Each checkout line has `+` and `−` buttons and a text field for changing its quantity, plus an `×` button for removing the item entirely. The `−` button stops at one; removal uses `×`.
- The cashier can see every item in the current transaction and verify it against the customer's physical items. Each item shows its name, quantity, unit price, and line total (`quantity × unit price`).
- The transaction shows the sum of all line totals, GST equal to 9% of that sum, and the final amount payable equal to the sum plus GST. The cost breakdown updates as items are scanned or edited.
- On the checkout screen, subtotal sits above GST in a column at the bottom right, with a larger payable amount in the column to its right. Stash sale, a separate Cancel sale action, and a visually primary Complete sale action sit at the bottom right. The item list has no empty leading column or unused bottom removal button. The catalog status shows the selected filename and usable product count compactly, with the full path available on demand. Scan feedback remains visible after the scan input is refocused.
- If the application is accidentally closed or crashes during a transaction, the cashier can recover that transaction's state and continue it on restart.

### 3. Stashed transactions

- The cashier can stash a current transaction when a customer leaves temporarily, serve other customers, and later resume the stashed transaction without rescanning its items.
- The stashed sales page has a stash-number search bar at the top. It shows matching stash numbers and creation date/time on the left, without item counts or totals. Clicking one displays its item details and totals on the right, using the receipt layout with a stash reference. The cashier can load one to continue adding items.
- Clicking a stashed-sale row selects it for preview and Resume selected; a row hidden by search is no longer selected for resume. Checkboxes are only for bulk deletion and remain checked across search changes. The page shows the checked count, including hidden checked rows. Delete selected deletes those checked stashes, and a separate Delete all deletes every stash regardless of search. The cashier can also delete one quickly with an `×` button beside its entry. Every deletion asks for confirmation first.

### 4. Completing or cancelling a transaction

- The cashier can cancel the current transaction, clearing its items when the customer does not proceed with the purchase.
- Before closing a transaction, the cashier selects a payment method using radio buttons. The confirmation displays it, and the application saves it with the sale details.
- Settings has separate company-name and GST-registration-number sections for the receipt header, and manages payment methods. New databases start with Cash, Credit/Debit Card, Paynow QR, and NETS. Names must be unique regardless of case, and at least one method must remain.
- The application generates a compact, 32-character-wide sales receipt. Nonblank configured company name and GST registration number appear at the top, on separate lines, followed by the receipt number and transaction date and time in `dd/MM/yyyy HH:mm:ss` format on separate lines. Receipt numbers have the form `R-ddMMyyyy-XXXXXXXX`; the eight-digit counter starts at `00000000` each local day and remains unique after deletions. Each item shows its name, then quantity × unit price and a right-aligned line total. Right-aligned subtotal before tax, GST, final total, and the saved payment method follow. The receipt has no thank-you message. The cashier can print it.

### 5. Transaction history

- The history page shows receipt numbers and completion date/time on the left, without item counts or totals, and the selected transaction's receipt on the right.
- The history page has a receipt-number search bar and an inclusive date-range filter. Either date may be left empty for an open-ended range. A Clear dates button resets both date fields without clearing receipt-number search.
- Clicking a history row selects its receipt for preview and Print receipt; a row hidden by filtering is no longer selected for printing. The preview has a clear heading. Checkboxes at the left are only for bulk deletion; they remain checked across filter changes, and the page shows the checked count including hidden rows. The cashier can delete checked transactions together, delete one quickly with an `×` beside its entry, or use a separate Delete all action for every transaction regardless of filters. Every deletion asks for confirmation and removes the sales from statistics.
- Print receipt prints the currently visible highlighted transaction. With no highlighted transaction, it reports an error without printing, regardless of checked boxes.

### 6. Sales statistics

- The summary page shows completed-sale statistics for an inclusive date range. Either date may be empty; Today selects today's date at both ends, and All transactions clears both dates.
- Show the selected period's transaction count, pre-GST revenue, GST collected, and total amount collected as prominent totals above an item sales table with product name, quantity, and revenue before GST. The table can be sorted by each of these columns. A matching period with no completed sales shows an explanatory empty state and zero totals.
- Print the sales summary for the currently selected period after a confirmation that names its date range. Format the report like a sales receipt, with 32-character rows, separators, item details, and aligned totals.
- The cashier can see the total sales amount both before and after GST, as well as the number of transactions.
- The cashier can see the total quantity sold for each item across transactions.
- The cashier can see average sales by day and total sales within a selected date range.
- The cashier can see items ranked by quantity sold and by revenue generated. The item revenue ranking uses prices before GST.
- The cashier can generate and print a cumulative summary of all completed sales up to the current point.
- The cashier can export the Summary page's selected date range as a CSV sales report using a button beside Print sales summary. The report follows `sales-report-2026-12-01-to-2026-12-01.csv`: a report heading and generation time, summary totals, a day-by-day breakdown, top-selling items, and individual transactions. Open-ended date filters have the same meaning as on the Summary page.
- The Summary page groups date filters and the active period description near Print sales summary and Export sales report. An invalid date range shows an inline error and prevents either report action.
- Checkout, Stashed sales, History, Summary, and Settings use consistent page headings, filter areas, content areas, and action placement. Toolbars wrap or reflow at the supported narrow window size rather than clipping controls, and action emphasis, typography, spacing, and feedback follow one visual style.

## Required features

### 1. Start a sale and load products

- Provide a file picker for the cashier to select a local product source file for the current sale.
- Read the `Summary Data` worksheet of an `.xlsx` workbook in the product input format above. Match `Product Short Name`, `Price`, and `Product Barcode` by header name and skip the header row.
- Show whether the source file loaded successfully and report missing or unusable barcode, name, or price data so the cashier can correct the workbook.
- Disable barcode scanning and checkout until a product file has been selected and its required fields can be read. Scanned barcodes must be matched against the loaded products.

### 2. Build and edit the active transaction

- Focus the barcode input automatically after a usable workbook loads and keep it ready on the checkout screen for a keyboard-style scanner. Full-barcode lookup is the default mode. A successful scan adds the matching product with quantity one; another scan of the same barcode increments its quantity by one. Provide an explicit toggle for backup entry of exactly the last six barcode characters, with clear mode cues and feedback for invalid, missing, or ambiguous entries.
- Show a clear message when a scanned barcode has no matching product, without adding an item or changing the totals.
- List every product in the active transaction with its name, barcode, unit price, quantity, and line total. Update the list immediately after scans and edits.
- Give each line `+` and `−` quantity buttons, a quantity text field, and an `×` removal button. Accept positive whole numbers in the text field, prevent `−` from going below one, and use `×` to remove the whole line. Do not require row selection for these actions.
- Use the checkout table width for its populated columns without an empty leading column. Place subtotal above GST at the bottom right, show a larger payable amount to their right, and align Stash sale, Cancel sale, and a visually primary Complete sale action to the bottom right. Show a compact loaded filename and usable product count, with the full source path available on demand; keep scan feedback visible when focus returns to the barcode field.
- Show a live subtotal equal to the sum of line totals, GST equal to 9% of that subtotal, and a final amount payable equal to subtotal plus GST. Recalculate these values after every change.
- Keep the displayed, stored, and printed monetary values consistent by using decimal currency calculations and one rounding policy.

### 3. Recover and stash unfinished work

- Save the active transaction after each item addition, quantity edit, and removal. On restart after a crash or accidental closure, restore the unfinished transaction with its items and quantities.
- Allow the cashier to stash the active transaction and begin serving another customer. Keep each stashed transaction separate from the active transaction and from completed sales.
- Provide a stash-number search bar above the split view of stashed transactions. Search matches the displayed short number or full stash identifier. Show each stash number and creation date/time in `dd/MM/yyyy HH:mm:ss` format on the left, without item counts or totals. Clicking one entry highlights it and shows its receipt-formatted preview on the right. Resume selected acts on that visible highlighted entry; filtering it out clears the actionable selection. Put a checkbox at the left of each entry only for bulk deletion, retaining checks across search changes. Show the checked count including hidden entries; Delete selected deletes all checked stashes.
- Provide an `×` button beside each entry for quick deletion and a Delete all action. Confirm the exact deletion scope before every delete operation.

### 4. Cancel or complete a sale

- Provide a cancel action that clears the active transaction without recording a completed sale.
- Ask the cashier to select a configured payment method with radio buttons, then ask whether to close the transaction while displaying that method, without a separate receipt or transaction review step.
- When confirmed, record one completed transaction in SQLite with its items, quantities, unit prices, subtotal, GST, total payable, payment method, and completion time. Preserve the item and payment details used at the time of sale even if the source file or payment settings change later.
- Clear the active transaction after successful completion. A printing failure must not create a duplicate completed sale; the cashier can print the saved receipt again from history.
- Apart from the items and costs of the transaction, it should also record the date and time at which the transaction was made.
- Provide separate Settings sections to save the company name and GST registration number used on receipts, plus controls for adding and removing payment methods. Reject blank or case-insensitive duplicate payment names and prevent removal of the last method. Keep saved payment methods on historical sales after settings changes.

### 5. View and correct transaction history

- Show completed transactions in a split view with the list on the left and the selected sale's receipt under a clear preview heading on the right.
- Search by receipt number and filter by an inclusive start and end date; allow either date to be empty. A Clear dates button resets both date fields while retaining the receipt-number search. Keep checkbox selections while filters change. Clicking a row previews its receipt independently of checkbox selection.
- Put a checkbox at the left of each history entry only for bulk deletion. Print receipt uses the currently visible highlighted row and reports an error when no row is highlighted; filtering out that row clears the actionable selection. Checking rows does not change the print target. Show the checked count including rows hidden by filters. Delete selected removes all checked sales, including those hidden by filters; also provide per-entry `×` deletion and a separate Delete all action. Confirm every deletion before changing history and statistics.
- Generate and print the compact sales receipt for a newly completed transaction or any selected past transaction. Show each item's name, quantity × unit price, and right-aligned line total, then the subtotal before GST, 9% GST, final total (subtotal plus GST), and saved payment method. The header shows nonblank configured company name and GST registration number above the `R-ddMMyyyy-XXXXXXXX` receipt number and transaction date/time, each on separate lines. Stash previews retain their `S#` identifier and date/time layout. Reprints use the current company and GST settings.
- Remove deleted transactions' contribution from sales statistics and the cumulative sales summary.

### 6. Review sales statistics

- Show completed transaction count and the selected period's total revenue before GST, GST collected, and total amount collected as prominent totals above the item table. Show an explanatory empty state when no sale matches.
- Allow either date to be empty. Today sets both dates to today; All transactions clears both dates.
- Keep the date controls and active-period description near Print sales summary and Export sales report. Show reversed-range validation inline and prevent report actions until the range is valid.
- Show an item table with product name, quantity sold, and revenue before GST for the selected period. Clicking a column header sorts by that column.
- Calculate statistics from the remaining completed transactions so cancelled, unfinished, stashed, and deleted transactions are not counted.
- In Settings, place the add-payment-method field and Add action above the payment-method list. Require confirmation before Remove selected, and explain on the page why removal is disabled when no method is selected or the last remaining method must be kept.

### 7. Print a cumulative sales summary

- Generate a summary of completed sales in the selected inclusive date range up to the time the report is created, rather than individual receipts combined into one printout. Empty date fields include all dates on that side of the range.
- Include the selected period, generation time, transaction count, total sales before GST, GST collected, and total sales including GST. Include per-item quantities and revenue. Use the receipt's compact layout, separators, and aligned monetary amounts.
- Confirm the date range with the cashier before printing.
- Let the cashier print the summary using a locally available printer, with no internet connection required.

### 8. Export a detailed CSV sales report

- Place an Export sales report button beside Print sales summary on the Summary page. Let the cashier choose where to save the CSV, and export the currently selected inclusive date range; either end may be empty.
- Follow the supplied `sales-report-2026-12-01-to-2026-12-01.csv` section order and field labels: report heading and generation time; `SUMMARY`; `DAY-BY-DAY BREAKDOWN`; `TOP SELLING ITEMS`; `TRANSACTIONS`. Add an `Other` payment column to the daily breakdown for NETS and configured methods other than Cash, Credit/Debit Card, and Paynow QR.
- Show completed order count, units sold, subtotal before GST, GST collected, total including GST, average total per completed order, and refunded/voided order count. The current application has no refund or void workflow, so refunded/voided count is zero and every exported transaction has `Completed` status.
- Include daily order count, GST, and total collected by payment category; top-selling item name, saved barcode, quantity, pre-GST revenue, allocated GST, and total inclusive of GST, grouped by barcode; and each completed transaction's receipt number, date, time, status, exact saved payment-method name, subtotal, GST, and total.
- Retain saved SKU values for compatibility with existing sales data, but identify and group Top Selling Items by saved barcode. Existing sale items whose SKU was not recorded retain a blank SKU after database migration.
- Generate the report from remaining completed sales as of export time. Cancelled, stashed, active, and deleted sales do not contribute. A cancelled save or failed file write leaves saved sales unchanged and reports the outcome. Quote CSV fields containing commas, quotes, or line breaks correctly.
