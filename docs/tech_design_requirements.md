
## Technical design requirements

### Application and deployment

- Implement the desktop application in Java with JavaFX for the user interface.
- Use SQLite for local storage through a bundled SQLite JDBC driver. The application must not require a separate database installation, database server, or network connection.
- Package the application with `jlink` and `jpackage` so the cashier can install and run it without installing Java separately. Include only the Java modules and native dependencies needed by the application, and make the installer usable without internet access.
- Keep the runtime and installer as small as practical. Avoid a browser engine, web server, cloud service, or dependencies that do not support a required feature.

### Product input and checkout

- Use the selected local `.xlsx` workbook in the format of `Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx` as the catalog for barcode lookup. Read product rows from `Summary Data`, identify `Product Barcode`, `Product Short Name`, and `Price` by header name, and skip the header row. No cashier column mapping or header-row choice is needed. Keep workbook reading separate from checkout logic. Product CSV import is not supported.
- Treat text values in `Product Barcode` as exact identifiers so leading zeros and letter suffixes survive import. Require usable barcode, name, and price values and report missing or invalid rows. Other workbook columns and sheets are not needed for barcode matching or the standard receipt.
- Accept input from a barcode scanner operating as a keyboard device, allowing a scan to add or increment an item without mouse interaction. Keep the scan input ready during checkout while still allowing manual quantity changes and item removal.
- Keep exact full-barcode lookup as the default checkout input mode. Provide a visible toggle for a backup mode accepting exactly six characters and matching them exactly, including letter case, to the final six characters of a loaded barcode. Add a product only when the suffix identifies one catalog item; report invalid, missing, and ambiguous entries without changing the sale. Persist the matched product's full barcode and details.
- Calculate money with decimal arithmetic rather than floating-point values. Apply the 9% GST rule and currency rounding consistently to the live transaction, stored transaction, receipt, and sales statistics.

### Local data and recovery

- Store the current in-progress transaction, stashed transactions, and completed transactions in SQLite. Persist changes to an in-progress transaction as they occur so it can be restored after an unexpected shutdown.
- Complete, cancel, stash, resume, and delete transactions with database operations that leave the stored state consistent if the application stops unexpectedly.
- Save each completed item's barcode, name, quantity, and unit price with the transaction so its history and receipt remain accurate even if the product source file later changes.
- Save each newly completed item's barcode with the transaction and use it to group Top Selling Items in CSV reports. Retain saved SKU values for database compatibility. Migrate existing databases without deleting sales.
- Derive sales statistics and the cumulative sales summary from completed transactions. Removing an accidentally created completed transaction must update those totals.
- Derive the CSV sales report from the same remaining completed transactions and saved monetary values, names, barcodes, receipt numbers, payment methods, and completion times. Do not look up historical report details in the currently selected product workbook or current payment-method settings.

### Printing

- Use JavaFX printing to print a completed transaction's receipt, reprint a past transaction's receipt, and print the cumulative sales summary through the current point.
- Show each receipt item's name, unit price, quantity, and line total, followed by the subtotal before GST, 9% GST, and final total. Include the transaction date and time.
- Generate receipts and the sales summary from locally stored transaction data so printing works offline.

### Desktop interface

- Keep the barcode input ready for scanner use after routine checkout actions. Show scan success or failure feedback that remains readable when focus returns to that input. Display the selected catalog's filename and usable product count compactly, with the complete path available on demand.
- Make Complete sale the prominent checkout action and keep Cancel sale separate from it. In Stashed sales, the highlighted visible row controls preview and Resume selected. In History, the highlighted visible row controls receipt preview and Print receipt. If a filter hides that row, clear the actionable row selection. Checkboxes on those pages select only for bulk deletion; show a checked count that includes checked rows hidden by filters.
- Keep Delete selected and Delete all separate on Stashed sales and History. Delete all covers every saved entry in that page, regardless of filtering. Preserve the existing confirmation requirement for every delete path.
- Put Summary transaction count, pre-GST revenue, GST, and total collected above the item table. Keep date filters and an active-period description near Print sales summary and Export sales report. Show a no-sales empty state and inline reversed-range feedback; invalid ranges cannot be printed or exported.
- Put independent company-name and GST-registration-number settings above the payment-method list. Put the payment-method add field and Add action above the list. Confirm Remove selected and explain on the page when it is disabled because no method is selected or only one remains. Show available payment methods as radio buttons during checkout; require one selection before continuing.
- Use a consistent heading, filter, content, and action structure across tabs. Reflow or wrap toolbars so their controls remain visible and usable at the supported minimum window size. Use consistent typography, spacing, action emphasis, and status/error feedback.

### CSV sales report

- Provide a save-file dialog from the Summary page, with an export button beside Print sales summary. Export the same inclusive local-date range currently selected there, including open-ended ranges.
- Write a local CSV with the supplied sales-report sample's section order and labels. Preserve its report-level summary, day-by-day breakdown, top-selling items, and transaction rows, adding an `Other` column for NETS and any configured payment method outside the three named sample categories. Top Selling Items includes saved barcode, pre-GST revenue, allocated GST, and total inclusive of GST; allocate each sale's saved GST across its lines so item totals reconcile to sales totals.
- Preserve exact saved payment-method names in transaction rows. Use saved totals, including the completed sale's subtotal and GST, so CSV totals reconcile with the Summary page. Generate valid quoted CSV for commas, quotation marks, and line breaks in text fields.
- Keep export read-only with respect to transactions. Report file-write failure and allow retry or a different destination. A cancelled save does not create a report or change sales.
