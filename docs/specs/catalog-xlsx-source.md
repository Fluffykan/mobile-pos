# XLSX-only product catalog source

## Purpose and scope

The cashier loads the product catalog from a local Excel workbook in the format of [`Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx`](../../Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx). The earlier product CSV import path is retired. Sales report export to CSV remains available.

**Sources:** The latest user request to load the catalog from the named workbook and remove all code referencing catalog CSV import (`USER`); the named workbook (`SAMPLE`); [PLAN.md](../../PLAN.md), product setup and checkout (`PLAN`); [technical design requirements](../tech_design_requirements.md), product input and local data (`TECH`); [master XLSX and detailed report specification](master-xlsx-and-detailed-report.md), POS-XLSX-001–006 (`MASTER`); and [warehouse POS specification](warehouse-pos.md), POS-CAT-001–006 (`POS`). This request supersedes the older documents' product CSV option.

**Inputs:** A local `.xlsx` workbook with a `Summary Data` worksheet; keyboard-style barcode scans. **Outputs:** A usable catalog for barcode lookup, visible load status and row diagnostics, and saved sale item details. CSV sales report files are a separate output, governed by the report specifications.

## Source reconciliation

- The sample workbook's `Summary Data` header row names `Product Barcode`, `Product Short Name`, and `Price` (currently columns D, E, and I). `Basic Information` and other columns are unrelated to checkout. Header names identify fields even if columns move. [SAMPLE; MASTER: POS-XLSX-002]
- PLAN, TECH, POS-CAT-002/003, and MASTER POS-XLSX-001 previously allowed or required product CSV import. The latest request removes that option. This changes only catalog input; CSV sales report export and its formatting requirements remain. [USER; PLAN; TECH; POS; MASTER]
- The earlier XLSX requirements already define row validation, duplicate handling, load recovery, and exact text barcodes. They remain applicable to the workbook-only workflow. [MASTER: POS-XLSX-002–006]

## Acceptance criteria

| ID | Acceptance criterion | Trace |
| --- | --- | --- |
| CAT-XLSX-001 | The catalog file picker offers `.xlsx` workbooks in the supplied format. Selecting a usable workbook makes it the current lookup catalog. Product CSV files are not offered or accepted as catalog input. Before a usable workbook is loaded, scanning and sale completion are unavailable. | USER: workbook-only catalog and removal of CSV import; SAMPLE; PLAN: product setup; MASTER: POS-XLSX-001 |
| CAT-XLSX-002 | The loader reads product rows from `Summary Data`, excludes the header row, and maps `Product Barcode`, `Product Short Name`, and `Price` by header name to barcode, displayed name, and pre-GST unit price. Moving these columns without changing their headers does not change the loaded products. Other workbook sheets and fields do not supply checkout products, prices, tax status, or barcode aliases. | SAMPLE: worksheet and fields; MASTER: POS-XLSX-002; PLAN: 9% GST calculation |
| CAT-XLSX-003 | A barcode stored as text in the workbook remains the exact scan identifier, including leading zeroes, long digit strings, and letter suffixes. For example, `030985021004` matches that complete scan value, while `30985021004` is different. The value stays exact in the active line and saved completed sale. | SAMPLE: text barcode cells; MASTER: POS-XLSX-003/006; TECH: saved barcode |
| CAT-XLSX-004 | A row with a blank barcode or name, or a blank, nonnumeric, negative, or more-than-two-decimal-place price, is excluded from lookup and reported with its worksheet row and reason. A later row with a duplicate usable barcode is likewise excluded and reported; the first usable row remains the match. Other valid rows still load. | MASTER: POS-XLSX-004; POS: POS-CAT-005; PLAN: report invalid product values |
| CAT-XLSX-005 | If the workbook is unreadable or corrupt, lacks `Summary Data` or any required header, or has zero usable products, loading visibly fails. The current usable catalog, if any, remains active after a failed replacement; otherwise scanning and sale completion stay unavailable. | MASTER: POS-XLSX-004; POS: POS-CAT-004/005; PLAN: checkout gating |
| CAT-XLSX-006 | A successful load shows the selected workbook filename and usable product count, exposes the full path on demand, and readies the barcode field. Scanning a known barcode adds its product or increments its existing active line using the workbook name and price. | MASTER: POS-XLSX-005; POS: POS-CAT-006 and POS-SALE-001/002; PLAN: checkout |
| CAT-XLSX-007 | Completed sale items retain the barcode, name, unit price, and quantity used at sale time. Reloading or replacing the workbook does not alter existing sales, receipts, statistics, or reports. Existing sales from before this catalog-source change remain available. | MASTER: POS-XLSX-006; TECH: local data and recovery; PLAN: sale persistence |
| CAT-XLSX-008 | No user-visible catalog import action, help text, setup instructions, or production catalog-import path presents product CSV as a supported source. The separate `Export sales report` action continues to offer CSV output with its established report content and behavior. | USER: remove all code referencing importing catalog from CSV; PLAN: CSV sales report; TECH: CSV sales report; EXCEL-BARCODE-001/005 |

## Error, recovery, and boundary behavior

- Partial row errors do not discard valid workbook rows. A failed replacement keeps the previous usable catalog; an initially failed load leaves checkout gated. [CAT-XLSX-004/005]
- Text barcodes retain their original characters. If a source cell is numeric and the workbook has already lost leading zeroes or significant digits, the importer cannot infer the missing characters. [MASTER: boundary cases]
- Restart can restore saved unfinished sale lines while further scans wait for a usable workbook to be loaded. [POS: POS-SALE-005]

## Exclusions

- This change does not remove CSV **sales report export**, revise report layouts, or change receipt, tax, payment, or sales arithmetic. [USER; PLAN: sales report export; EXCEL-BARCODE-001/005]
- Stock quantity, location, SKU, category, and tax metadata in the workbook do not govern barcode lookup or checkout. [SAMPLE; MASTER: POS-XLSX-002]

## Requirement change record

- 2026-12-03: Replaced the prior catalog CSV compatibility decision with workbook-only catalog input after the user explicitly requested removal of all catalog CSV import code. Retained CSV sales report export as a separate output. [USER; MASTER: earlier compatibility decision; PLAN: sales report]
