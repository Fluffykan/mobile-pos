# Warehouse Sale Point of Sale Plan

## App purpose

Build an offline desktop point of sale application for a warehouse sale. A cashier selects a product source file, maps its barcode, item name, and price columns, then uses a barcode scanner to build each customer's transaction. The application shows item quantities and prices, calculates the amount payable including 9% Goods and Services Tax (GST), and lets the cashier complete the sale and print a receipt. It stores transactions locally so the cashier can recover interrupted work, manage stashed sales, review past transactions, and inspect sales statistics. The application must work without internet access, and all data must be stored locally.

## User requirements

### 1. Product setup and startup

- The cashier can select the source file containing products for the current sale. The application uses that file to match scanned barcode values to products.
- Scanning and transaction processing are unavailable until a source file path has been selected.
- The source file provides three product fields: barcode value, item name, and price. When selecting the file, the cashier specifies the column for each field and whether the file has a header row, so the application can skip that row when reading products.

### 2. Current transaction

- Scanning a barcode adds the matching product to the current transaction. Scanning the same barcode again increases that product's quantity without requiring the cashier to interact with the application window.
- The cashier can manually change an item's quantity to correct accidental scans and can remove an item entirely when the customer no longer wants it.
- The cashier can see every item in the current transaction and verify it against the customer's physical items. Each item shows its name, quantity, unit price, and line total (`quantity × unit price`).
- The transaction shows the sum of all line totals, GST equal to 9% of that sum, and the final amount payable equal to the sum plus GST. The cost breakdown updates as items are scanned or edited.
- If the application is accidentally closed or crashes during a transaction, the cashier can recover that transaction's state and continue it on restart.

### 3. Stashed transactions

- The cashier can stash a current transaction when a customer leaves temporarily, serve other customers, and later resume the stashed transaction without rescanning its items.
- The cashier can view all stashed transactions, load one to continue adding items, and delete stashed transactions.

### 4. Completing or cancelling a transaction

- The cashier can cancel the current transaction, clearing its items when the customer does not proceed with the purchase.
- The cashier can confirm the items and complete a transaction. The application records its details, including the items sold and revenue earned, in a local database.
- The application generates a receipt with the completed transaction's details and allows the cashier to print it.

### 5. Transaction history

- The cashier can view a list of all past transactions and open an individual transaction to inspect its details.
- The cashier can delete an accidentally created transaction. The application warns the cashier before deletion.
- The cashier can generate and print a receipt for any past transaction.

### 6. Sales statistics

- The cashier can see the total sales amount both before and after GST, as well as the number of transactions.
- The cashier can see the total quantity sold for each item across transactions.
- The cashier can see average sales by day and total sales within a selected date range.
- The cashier can see items ranked by quantity sold and by revenue generated. The item revenue ranking uses prices before GST.
- The cashier can generate and print a cumulative summary of all completed sales up to the current point.

## Technical design requirements

### Application and deployment

- Implement the desktop application in Java with JavaFX for the user interface.
- Use SQLite for local storage through a bundled SQLite JDBC driver. The application must not require a separate database installation, database server, or network connection.
- Package the application with `jlink` and `jpackage` so the cashier can install and run it without installing Java separately. Include only the Java modules and native dependencies needed by the application, and make the installer usable without internet access.
- Keep the runtime and installer as small as practical. Avoid a browser engine, web server, cloud service, or dependencies that do not support a required feature.

### Product input and checkout

- Use the selected local product file as the catalog for barcode lookup. Keep the file reader separate from checkout logic so the supported file format can be specified without changing transaction behavior. Preserve the cashier's column mapping and header-row choice during the active sale.
- Accept input from a barcode scanner operating as a keyboard device, allowing a scan to add or increment an item without mouse interaction. Keep the scan input ready during checkout while still allowing manual quantity changes and item removal.
- Calculate money with decimal arithmetic rather than floating-point values. Apply the 9% GST rule and currency rounding consistently to the live transaction, stored transaction, receipt, and sales statistics.

### Local data and recovery

- Store the current in-progress transaction, stashed transactions, and completed transactions in SQLite. Persist changes to an in-progress transaction as they occur so it can be restored after an unexpected shutdown.
- Complete, cancel, stash, resume, and delete transactions with database operations that leave the stored state consistent if the application stops unexpectedly.
- Save each completed item's barcode, name, quantity, and unit price with the transaction so its history and receipt remain accurate even if the product source file later changes.
- Derive sales statistics and the cumulative sales summary from completed transactions. Removing an accidentally created completed transaction must update those totals.

### Printing

- Use JavaFX printing to print a completed transaction's receipt, reprint a past transaction's receipt, and print the cumulative sales summary through the current point.
- Generate receipts and the sales summary from locally stored transaction data so printing works offline.

## Required features

### 1. Start a sale and load products

- Provide a file picker for the cashier to select a local product source file for the current sale.
- Let the cashier assign the barcode, item name, and price fields to columns in that file, and indicate whether its first row is a header. Read product data using that mapping and skip the first row only when it is marked as a header.
- Show whether the source file loaded successfully and report missing or unusable barcode, name, or price data so the cashier can correct the file or mapping.
- Disable barcode scanning and checkout until a product file has been selected and its required fields can be read. Scanned barcodes must be matched against the loaded products.

### 2. Build and edit the active transaction

- Keep barcode input ready on the checkout screen for a keyboard-style scanner. A successful scan adds the matching product with quantity one; another scan of the same barcode increments its quantity by one.
- Show a clear message when a scanned barcode has no matching product, without adding an item or changing the totals.
- List every product in the active transaction with its name, barcode, unit price, quantity, and line total. Update the list immediately after scans and edits.
- Allow the cashier to set an existing item's quantity manually and to remove an item from the transaction entirely.
- Show a live subtotal equal to the sum of line totals, GST equal to 9% of that subtotal, and a final amount payable equal to subtotal plus GST. Recalculate these values after every change.
- Keep the displayed, stored, and printed monetary values consistent by using decimal currency calculations and one rounding policy.

### 3. Recover and stash unfinished work

- Save the active transaction after each item addition, quantity edit, and removal. On restart after a crash or accidental closure, restore the unfinished transaction with its items and quantities.
- Allow the cashier to stash the active transaction and begin serving another customer. Keep each stashed transaction separate from the active transaction and from completed sales.
- Provide a list of all stashed transactions with enough information to identify each one. Allow the cashier to load one, continue scanning or editing it, and delete one that is no longer needed.

### 4. Cancel or complete a sale

- Provide a cancel action that clears the active transaction without recording a completed sale.
- Let the cashier review the transaction's items and totals before confirming completion.
- When confirmed, record one completed transaction in SQLite with its items, quantities, unit prices, subtotal, GST, total payable, and completion time. Preserve the item details used at the time of sale even if the source file changes later.
- Clear the active transaction after successful completion. A printing failure must not create a duplicate completed sale; the cashier can print the saved receipt again from history.

### 5. View and correct transaction history

- List completed transactions and allow the cashier to open one to see its item breakdown, subtotal, GST, and total.
- Generate and print a receipt for a newly completed transaction or any selected past transaction. Include the transaction details and cost breakdown shown in history.
- Allow deletion of an accidentally recorded completed transaction only after a warning and confirmation. Remove its contribution from sales statistics and the cumulative sales summary.

### 6. Review sales statistics

- Show the number of completed transactions and total sales before GST, GST collected, and total sales including GST.
- Show the total quantity sold for each item across completed transactions.
- Provide date-range sales totals and average sales by day.
- Rank items by quantity sold and separately by revenue generated before GST.
- Calculate statistics from the remaining completed transactions so cancelled, unfinished, stashed, and deleted transactions are not counted.

### 7. Print a cumulative sales summary

- Generate a summary of all completed sales recorded up to the time the report is created, rather than individual receipts combined into one printout.
- Include the report's generation time, transaction count, total sales before GST, GST collected, and total sales including GST. Include per-item quantities sold so the summary reflects the sale activity represented in the statistics.
- Let the cashier print the summary using a locally available printer, with no internet connection required.
