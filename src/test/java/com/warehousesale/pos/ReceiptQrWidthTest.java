package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

/** Sizing contract for the outer PayNow QR block on preview and printed receipts. */
class ReceiptQrWidthTest {
    private static final double PIXEL_TOLERANCE = 0.01;
    @TempDir(factory = PayNowTestTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;

    @Test // RQR-WIDTH-001, RQR-WIDTH-003, RQR-WIDTH-005
    void historyPreviewMatchesRenderedReceiptFontAndTextLeftEdge() throws Exception {
        Path home = directory.resolve("preview-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        Files.createDirectories(db.getParent());
        PosRepository repo = new PosRepository(db);
        CompletedSale noUen = repo.complete(List.of(
                new SaleLine("N", "No UEN", new BigDecimal("1.00"), 1)), "Paynow QR");
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale paynow = repo.complete(List.of(
                new SaleLine("A", "Item", new BigDecimal("10.00"), 1)), "Paynow QR");
        CompletedSale cash = repo.complete(List.of(
                new SaleLine("B", "Other", new BigDecimal("2.00"), 1)), "Cash");
        CompletedSale zeroTotal = repo.complete(List.of(
                new SaleLine("Z", "Free", BigDecimal.ZERO, 1)), "Paynow QR");

        ensureToolkit();
        String priorHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Stage stage = null;
        try {
            stage = fx(Stage::new);
            Stage window = stage;
            fx(() -> { new PosApplication().start(window); return null; });
            fx(() -> {
                TabPane tabs = (TabPane) window.getScene().getRoot();
                Tab historyTab = tabs.getTabs().stream().filter(tab -> "History".equals(tab.getText()))
                        .findFirst().orElseThrow();
                tabs.getSelectionModel().select(historyTab);
                tabs.applyCss();
                tabs.layout();
                Node history = historyTab.getContent();
                ListView<?> list = only(history, ListView.class);
                TextArea receipt = only(history, TextArea.class);
                ImageView qr = only(history, ImageView.class);
                list.getSelectionModel().select(list.getItems().stream()
                        .map(CompletedSale.class::cast).map(CompletedSale::id).toList().indexOf(paynow.id()));
                tabs.applyCss();
                tabs.layout();

                assertTrue(qr.getImage() != null, "Eligible sale should show its QR");
                assertEquals(rowWidth(receipt.getFont()), qr.getFitWidth(), PIXEL_TOLERANCE);
                assertEquals(qr.getFitWidth(), qr.getFitHeight(), PIXEL_TOLERANCE);
                Node renderedText = receipt.lookup(".text");
                assertTrue(renderedText != null, "Receipt text skin should be laid out");
                assertEquals(renderedText.localToScene(0, 0).getX(),
                        qr.localToScene(0, 0).getX(), 1.0,
                        "QR should start at the receipt text, not the preview pane edge");

                for (CompletedSale withoutQr : List.of(cash, noUen, zeroTotal)) {
                    list.getSelectionModel().select(list.getItems().stream()
                            .map(CompletedSale.class::cast).map(CompletedSale::id).toList().indexOf(withoutQr.id()));
                    tabs.applyCss();
                    tabs.layout();
                    assertTrue(qr.getImage() == null, withoutQr.paymentMethod() + " should have no QR graphic");
                    assertTrue(!qr.isManaged() || qr.getBoundsInLocal().getHeight() <= PIXEL_TOLERANCE,
                            withoutQr.paymentMethod() + " should have no QR-size placeholder");
                }
                list.getSelectionModel().select(list.getItems().stream()
                        .map(CompletedSale.class::cast).map(CompletedSale::id).toList().indexOf(paynow.id()));
                tabs.applyCss();
                tabs.layout();
                assertTrue(qr.getImage() != null, "Returning to an eligible sale should restore its QR");
                assertEquals(rowWidth(receipt.getFont()), qr.getFitWidth(), PIXEL_TOLERANCE);
                assertTrue(qr.isManaged(), "Eligible QR should occupy the receipt preview");
                return null;
            });
        } finally {
            if (stage != null) {
                Stage window = stage;
                fx(() -> { window.close(); return null; });
            }
            System.setProperty("user.home", priorHome);
        }
    }

    @Test // RQR-WIDTH-001, RQR-WIDTH-002, RQR-WIDTH-003
    void eachReceiptFontUsesTheWidthOfOneCompleteThirtyTwoCharacterRow() {
        Font previewFont = Font.font("Consolas", 13);
        Font printFont = Font.font("Monospaced", 9);

        double previewRow = rowWidth(previewFont);
        double printedRow = rowWidth(printFont);

        assertEquals(previewRow, PosApplication.receiptTextWidth(previewFont), PIXEL_TOLERANCE);
        assertEquals(printedRow, PosApplication.receiptTextWidth(printFont), PIXEL_TOLERANCE);
        assertTrue(previewRow > printedRow, "Preview and print fonts have different physical widths");
        assertEquals(previewRow, PosApplication.qrSideForTextWidth(previewRow), PIXEL_TOLERANCE);
        assertEquals(printedRow, PosApplication.qrSideForTextWidth(printedRow), PIXEL_TOLERANCE);
    }

    @Test // RQR-WIDTH-002, RQR-WIDTH-003
    void fittingPrinterPagesKeepTheTextBlockTargetInsteadOfFillingThePage() {
        double target = PosApplication.receiptTextWidth(Font.font("Monospaced", 9));

        assertEquals(target, PosApplication.printedQrSide(target + 16, target + 16, target), PIXEL_TOLERANCE);
        assertEquals(target, PosApplication.printedQrSide(target + 300, target + 400, target), PIXEL_TOLERANCE);
        assertEquals(target, PosApplication.printedQrSide(target + 16, target + 500, target), PIXEL_TOLERANCE);
    }

    @Test // RQR-WIDTH-004
    void undersizedPrinterPagesReportFailureInsteadOfShrinkingTheCode() {
        double target = PosApplication.receiptTextWidth(Font.font("Monospaced", 9));

        assertThrows(IllegalArgumentException.class,
                () -> PosApplication.printedQrSide(target - 1, target + 500, target));
        assertThrows(IllegalArgumentException.class,
                () -> PosApplication.printedQrSide(target + 500, target - 1, target));
        assertThrows(IllegalArgumentException.class,
                () -> PosApplication.printedQrSide(Double.NaN, target + 500, target));
    }

    @Test // RQR-WIDTH-001, RQR-WIDTH-002, RQR-WIDTH-004
    void outerSquareRetainsItsClearMarginAndRejectsUnscannableTargets() throws Exception {
        Image image = PayNowQr.image("receipt-width", 480);
        assertEquals(image.getWidth(), image.getHeight(), PIXEL_TOLERANCE);
        for (int x = 0; x < image.getWidth(); x++) {
            assertEquals(0xffffffff, image.getPixelReader().getArgb(x, 0));
            assertEquals(0xffffffff, image.getPixelReader().getArgb(x, (int) image.getHeight() - 1));
        }
        for (int y = 0; y < image.getHeight(); y++) {
            assertEquals(0xffffffff, image.getPixelReader().getArgb(0, y));
            assertEquals(0xffffffff, image.getPixelReader().getArgb((int) image.getWidth() - 1, y));
        }
        assertEquals(120, PosApplication.qrSideForTextWidth(120), PIXEL_TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> PosApplication.qrSideForTextWidth(119.99));
        assertThrows(IllegalArgumentException.class, () -> PosApplication.qrSideForTextWidth(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> PosApplication.qrSideForTextWidth(Double.POSITIVE_INFINITY));
    }

    private static double rowWidth(Font font) {
        Text row = new Text("-".repeat(32));
        row.setFont(font);
        return row.getLayoutBounds().getWidth();
    }

    private static void ensureToolkit() throws Exception {
        CompletableFuture<Void> started = new CompletableFuture<>();
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                started.complete(null);
            });
            started.get(15, TimeUnit.SECONDS);
        } catch (IllegalStateException alreadyStarted) {
            // Another JavaFX test has already initialized the process-wide toolkit.
        }
    }

    private static <T> T fx(Supplier<T> action) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try { result.complete(action.get()); }
            catch (Throwable error) { result.completeExceptionally(error); }
        });
        return result.get(15, TimeUnit.SECONDS);
    }

    private static List<Node> descendants(Node root) {
        List<Node> found = new ArrayList<>();
        found.add(root);
        if (root instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable()) found.addAll(descendants(child));
        return found;
    }

    private static <T extends Node> T only(Node root, Class<T> type) {
        List<T> found = descendants(root).stream().filter(type::isInstance).map(type::cast).toList();
        assertEquals(1, found.size(), "Expected one " + type.getSimpleName());
        return found.getFirst();
    }
}
