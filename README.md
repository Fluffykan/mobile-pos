# Warehouse Sale POS

Offline desktop point of sale for a warehouse sale. It loads a product workbook or CSV, accepts keyboard-style barcode scans, saves unfinished and completed sales in SQLite, and prints receipts and sales summaries.

## Requirements

- Windows for the native installer task
- JDK 21 to build the application (the packaged app includes its own runtime)

## Build and run

```powershell
.\gradlew.bat build
.\gradlew.bat run
```

On first startup, select an `.xlsx` file in the format of `Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx`. The app reads `Product Barcode`, `Product Short Name`, and `Price` from its `Summary Data` sheet; the other workbook columns are ignored. The earlier CSV format is also supported: `PRice List Template.csv` shows its `Name`, `Price`, and `Barcode` headers. The SQLite database is stored at `%USERPROFILE%\.warehouse-sale-pos\pos.db`. An unfinished sale is restored from this database on restart; select a product file again to continue scanning.

On the Summary page, **Export sales report** defaults to an `.xlsx` workbook for Excel viewing and also offers CSV as an exact-value interchange format. Both follow `sales-report-all-to-all.csv`: period totals and aggregate top-selling items appear on the left, with an item-by-item transaction breakdown on the right, ordered from oldest to newest. The workbook stores barcodes as text so leading zeroes and long digit strings stay intact. CSV preserves each barcode's exact raw field, but opening a CSV directly in Excel may still cause Excel to convert barcode-looking values; choose `.xlsx` for Excel viewing.

## Package for offline use

```powershell
.\gradlew.bat packageApp
.\gradlew.bat packagePortableZip
.\gradlew.bat packageInstaller
```

`packageApp` creates a self-contained app image in `build/package`. `packagePortableZip` bundles that image in `build/distributions` for offline copying and extraction. `packageInstaller` creates a Windows `.exe` installer in `build/installer` and requires WiX `candle.exe` and `light.exe` on `PATH`. The packaged application includes a compact Java 21 runtime and requires no internet connection.

To build the installer without installing WiX system-wide, download the [official WiX 3.14.1 portable binaries](https://github.com/wixtoolset/wix3/releases/tag/wix3141rtm) and extract them into `.local-tools/wix314` so that `candle.exe` and `light.exe` are directly inside that directory. The Gradle installer task detects this location automatically. The portable ZIP and installer can then be copied to a cashier's offline computer.
