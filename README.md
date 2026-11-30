# Warehouse Sale POS

Offline desktop point of sale for a warehouse sale. It loads the supplied product CSV, accepts keyboard-style barcode scans, saves unfinished and completed sales in SQLite, and prints receipts and sales summaries.

## Requirements

- Windows for the native installer task
- JDK 21 to build the application (the packaged app includes its own runtime)

## Build and run

```powershell
.\gradlew.bat build
.\gradlew.bat run
```

On first startup, select a CSV with `Name`, `Price`, and `Barcode` headers. The included `PRice List Template.csv` shows the accepted format. The SQLite database is stored at `%USERPROFILE%\.warehouse-sale-pos\pos.db`. An unfinished sale is restored from this database on restart; select a product CSV again to continue scanning.

## Package for offline use

```powershell
.\gradlew.bat packageApp
.\gradlew.bat packagePortableZip
.\gradlew.bat packageInstaller
```

`packageApp` creates a self-contained app image in `build/package`. `packagePortableZip` bundles that image in `build/distributions` for offline copying and extraction. `packageInstaller` creates a Windows `.exe` installer in `build/installer` and requires WiX `candle.exe` and `light.exe` on `PATH`. The packaged application includes a compact Java 21 runtime and requires no internet connection.

To build the installer without installing WiX system-wide, download the [official WiX 3.14.1 portable binaries](https://github.com/wixtoolset/wix3/releases/tag/wix3141rtm) and extract them into `.local-tools/wix314` so that `candle.exe` and `light.exe` are directly inside that directory. The Gradle installer task detects this location automatically. The portable ZIP and installer can then be copied to a cashier's offline computer.
