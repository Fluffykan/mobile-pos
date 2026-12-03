package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

/** Rendered receipt reading order and QR placement, independent of printer hardware. */
class ReceiptQrPlacementTest {
    @TempDir(factory = PayNowTestTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;

    @Test // RQR-LAYOUT-001, RQR-WIDTH-001, RQR-WIDTH-003, RQR-WIDTH-005
    void historyPreviewPlacesQrAfterAllReceiptTextAndAdvisoryAfterQr() throws Exception {
        Path home = directory.resolve("history-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        Files.createDirectories(db.getParent());
        PosRepository repo = new PosRepository(db);
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale eligible = repo.complete(List.of(
                new SaleLine("A", "A long item name with comma, detail", new BigDecimal("10.00"), 1)), "Paynow QR");
        CompletedSale cash = repo.complete(List.of(
                new SaleLine("B", "Cash item", new BigDecimal("2.00"), 1)), "Cash");
        CompletedSale zero = repo.complete(List.of(
                new SaleLine("Z", "No charge", BigDecimal.ZERO, 1)), "Paynow QR");

        ensureToolkit();
        String previousHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        Stage stage = null;
        try {
            stage = fx(Stage::new);
            Stage window = stage;
            fx(() -> { new PosApplication().start(window); return null; });
            fx(() -> {
                TabPane tabs = (TabPane) window.getScene().getRoot();
                Tab history = tabs.getTabs().stream().filter(tab -> "History".equals(tab.getText()))
                        .findFirst().orElseThrow();
                tabs.getSelectionModel().select(history);
                Node root = history.getContent();
                ListView<?> list = only(root, ListView.class);
                TextArea receipt = only(root, TextArea.class);
                ImageView qr = only(root, ImageView.class);
                Label advisory = descendants(root).stream().filter(Label.class::isInstance)
                        .map(Label.class::cast).filter(label -> label.getStyleClass().contains("muted-text")
                                && label.getParent() == qr.getParent()).findFirst().orElseThrow();

                select(list, eligible);
                layout(window);
                assertNotNull(qr.getImage());
                assertTrue(receipt.getText().stripTrailing().endsWith("-".repeat(32)),
                        "The complete receipt, including its final rule, must precede the QR");
                assertFalse(receipt.getText().contains("Scan to pay"),
                        "The payment advisory belongs below the QR, outside receipt text");
                VBox content = (VBox) qr.getParent();
                assertEquals(List.of(receipt, qr, advisory), content.getChildren(),
                        "There must be no content between the complete receipt and QR");
                assertTrue(advisory.getText().contains("Scan to pay"));
                assertTrue(qr.isManaged() && advisory.isManaged());
                assertSceneOrder(receipt, qr, advisory);
                Node renderedReceiptText = receipt.lookup(".text");
                assertNotNull(renderedReceiptText, "Receipt text must render in the preview");
                assertEquals(renderedReceiptText.localToScene(0, 0).getX(),
                        qr.localToScene(0, 0).getX(), 1.0,
                        "QR left edge must align to the 32-character text block");
                List<Node> renderedLines = receipt.lookupAll(".text").stream().toList();
                assertTrue(renderedLines.size() > 1, "Receipt should render multiple text lines");
                double finalLineBottom = renderedLines.stream()
                        .map(line -> line.localToScene(line.getBoundsInLocal()).getMaxY())
                        .mapToDouble(Double::doubleValue).max().orElseThrow();
                Bounds code = qr.localToScene(qr.getBoundsInLocal());
                double gap = code.getMinY() - finalLineBottom;
                assertTrue(gap >= -1 && gap <= 24,
                        "QR must follow the final rendered receipt line without overlap or a large blank gap; gap="
                                + gap + ", rendered line count=" + renderedLines.size() + ", textArea="
                                + receipt.localToScene(receipt.getBoundsInLocal()) + ", QR=" + code);
                Text completeRow = new Text("M".repeat(32));
                completeRow.setFont(receipt.getFont());
                assertEquals(completeRow.getLayoutBounds().getWidth(), qr.getFitWidth(), 0.1);

                // Window size changes must keep the receipt-to-QR-to-advisory sequence.
                window.setWidth(820);
                window.setHeight(560);
                layout(window);
                assertSceneOrder(receipt, qr, advisory);

                select(list, cash);
                layout(window);
                assertNull(qr.getImage());
                assertFalse(qr.isManaged(), "Cash receipt must not reserve a QR square");
                assertFalse(advisory.isManaged(), "Cash receipt has no PayNow advisory");

                select(list, zero);
                layout(window);
                assertNull(qr.getImage());
                assertFalse(qr.isManaged(), "Zero-total PayNow receipt must not reserve a QR square");
                assertTrue(advisory.isManaged(), "Zero-total reason should remain visible");
                return null;
            });
        } finally {
            if (stage != null) {
                Stage window = stage;
                fx(() -> { window.close(); return null; });
            }
            System.setProperty("user.home", previousHome);
        }
    }

    @Test // RQR-LAYOUT-002, RQR-WIDTH-002, RQR-WIDTH-003
    void printCompositionPlacesFullWidthQrBelowFinalLineWhenSpaceFits() throws Exception {
        Font printFont = Font.font("Monospaced", 9);
        double rowWidth = rowWidth(printFont);
        double printableWidth = rowWidth + 100;
        double printableHeight = rowWidth + 500;
        WritableImage qr = PayNowQr.image("printed-receipt-qr", 480);
        String receipt = "RECEIPT\nTOTAL                 $10.90\n" + "-".repeat(32);

        List<Group> pages = PosApplication.composeReceiptPages(
                receipt, printFont, printableWidth, printableHeight, qr);

        assertEquals(1, pages.size(), "The QR should share the final text page when it fits");
        Group page = pages.getFirst();
        assertEquals(2, page.getChildren().size(), "Nothing may intervene between receipt and QR");
        Text text = (Text) page.getChildren().get(0);
        ImageView code = (ImageView) page.getChildren().get(1);
        assertTrue(text.getText().contains("-".repeat(32)), "Final receipt line must be present");
        assertEquals(rowWidth, code.getFitWidth(), 0.01);
        assertEquals(rowWidth, code.getFitHeight(), 0.01);
        assertEquals(text.getX(), code.getX(), 0.01, "QR must align to receipt text, not page width");
        assertTrue(text.getBoundsInParent().getMaxY() <= code.getBoundsInParent().getMinY() + 1,
                "QR must not cover any text");
        assertTrue(code.getBoundsInParent().getMaxX() <= printableWidth + 0.01);
        assertTrue(code.getBoundsInParent().getMaxY() <= printableHeight + 0.01);

        List<Group> withoutQr = PosApplication.composeReceiptPages(
                receipt, printFont, printableWidth, printableHeight, null);
        assertEquals(1, withoutQr.size());
        assertEquals(List.of(Text.class), withoutQr.getFirst().getChildren().stream()
                .map(Node::getClass).toList(), "Ineligible receipt must have no QR placeholder");
    }

    @Test // RQR-LAYOUT-002, RQR-WIDTH-002, RQR-WIDTH-003
    void formattedReceiptTrailingNewlineDoesNotAddBlankPrintLineOrPushFittingQrToNextPage() throws Exception {
        Font printFont = Font.font("Monospaced", 9);
        double rowWidth = rowWidth(printFont);
        CompletedSale sale = new CompletedSale("sale-1", LocalDateTime.of(2026, 12, 3, 10, 30),
                List.of(new SaleLine("A", "Item", new BigDecimal("10.00"), 1)),
                new BigDecimal("10.00"), new BigDecimal("0.90"), new BigDecimal("10.90"),
                "Paynow QR", "R-03122026-00000001", "201912345Z");
        String receipt = ReceiptFormatter.receipt(sale);
        assertTrue(receipt.endsWith("-".repeat(32) + "\n"),
                "This case must exercise the formatter's terminal newline");

        Text visibleText = new Text(receipt.stripTrailing());
        visibleText.setFont(printFont);
        visibleText.setX(8);
        visibleText.setY(printFont.getSize());
        // Allow a small gap below the final rendered line and an 8 px paper margin.
        double printableHeight = Math.ceil(visibleText.getBoundsInParent().getMaxY() + rowWidth + 24);
        double printableWidth = rowWidth + 32;
        WritableImage qr = PayNowQr.image(sale, 480);

        List<Group> pages = PosApplication.composeReceiptPages(
                receipt, printFont, printableWidth, printableHeight, qr);

        assertEquals(1, pages.size(),
                "The full-width QR should stay on the final text page when rendered content leaves room");
        assertEquals(2, pages.getFirst().getChildren().size());
        Text printedText = (Text) pages.getFirst().getChildren().get(0);
        ImageView code = (ImageView) pages.getFirst().getChildren().get(1);
        assertEquals(receipt.stripTrailing(), printedText.getText(),
                "Terminal newline must not become a blank printed line before the QR");
        double gap = code.getBoundsInParent().getMinY() - printedText.getBoundsInParent().getMaxY();
        assertTrue(gap >= 0 && gap <= 16, "QR should closely follow the final separator; gap=" + gap);
        assertEquals(rowWidth, code.getFitWidth(), 0.01);
        assertTrue(code.getBoundsInParent().getMaxY() <= printableHeight,
                "The QR must fit entirely within printable height");
    }

    @Test // RQR-LAYOUT-002, RQR-WIDTH-002, RQR-WIDTH-004
    void printCompositionAddsQrImmediatelyAfterFinalTextPageAtTightHeight() throws Exception {
        Font printFont = Font.font("Monospaced", 9);
        double rowWidth = rowWidth(printFont);
        double printableWidth = rowWidth + 8;
        double printableHeight = rowWidth;
        WritableImage qr = PayNowQr.image("printed-receipt-qr", 480);
        String receipt = "M".repeat(32) + "\n" + "ITEM\n".repeat(45) + "-".repeat(32);

        List<Group> pages = PosApplication.composeReceiptPages(
                receipt, printFont, printableWidth, printableHeight, qr);

        assertTrue(pages.size() > 2, "Long receipt should span multiple text pages");
        String printedText = pages.subList(0, pages.size() - 1).stream()
                .map(page -> ((Text) page.getChildren().getFirst()).getText())
                .reduce((first, next) -> first + "\n" + next).orElseThrow();
        assertTrue(printedText.contains("M".repeat(32)),
                "A complete 32-character receipt row must remain intact at the exact printable-width threshold");
        for (int index = 0; index < pages.size() - 1; index++) {
            assertEquals(1, pages.get(index).getChildren().size(),
                    "Earlier text pages must not contain a premature QR");
            assertTrue(pages.get(index).getChildren().getFirst() instanceof Text);
        }
        Text finalText = (Text) pages.get(pages.size() - 2).getChildren().getFirst();
        assertTrue(finalText.getText().contains("-".repeat(32)),
                "The final receipt text must immediately precede the QR page");
        Group qrPage = pages.getLast();
        assertEquals(1, qrPage.getChildren().size(), "The following page contains only the QR");
        ImageView code = (ImageView) qrPage.getChildren().getFirst();
        assertEquals(rowWidth, code.getFitWidth(), 0.01);
        assertEquals(rowWidth, code.getFitHeight(), 0.01);
        assertEquals(8, code.getBoundsInParent().getMinX(), 0.01);
        assertEquals(printableWidth, code.getBoundsInParent().getMaxX(), 0.01,
                "The outer QR square, including its quiet margin, must reach the printable right edge without clipping");
        assertEquals(0, code.getBoundsInParent().getMinY(), 0.01);
        assertEquals(printableHeight, code.getBoundsInParent().getMaxY(), 0.01,
                "The QR-only page must fit at exactly the QR's outer height");

        assertThrows(IllegalArgumentException.class, () -> PosApplication.composeReceiptPages(
                receipt, printFont, rowWidth + 7.5, printableHeight, qr),
                "A too-narrow page must report a sizing failure, not shrink the QR");
        assertThrows(IllegalArgumentException.class, () -> PosApplication.composeReceiptPages(
                receipt, printFont, printableWidth, rowWidth - 0.5, qr),
                "A too-short page must report a sizing failure, not clip the QR");
    }

    private static double rowWidth(Font font) {
        Text row = new Text("M".repeat(32));
        row.setFont(font);
        return row.getLayoutBounds().getWidth();
    }

    private static void assertSceneOrder(TextArea receipt, ImageView qr, Label advisory) {
        Bounds text = receipt.localToScene(receipt.getBoundsInLocal());
        Bounds code = qr.localToScene(qr.getBoundsInLocal());
        Bounds note = advisory.localToScene(advisory.getBoundsInLocal());
        assertTrue(text.getMaxY() <= code.getMinY() + 1,
                "QR must be below the receipt text surface");
        assertTrue(code.getMaxY() <= note.getMinY() + 1,
                "Advisory must follow the complete QR block");
    }

    private static void select(ListView<?> list, CompletedSale sale) {
        for (int index = 0; index < list.getItems().size(); index++) {
            if (((CompletedSale) list.getItems().get(index)).id().equals(sale.id())) {
                list.getSelectionModel().select(index);
                return;
            }
        }
        throw new AssertionError("Sale missing from History: " + sale.id());
    }

    private static void layout(Stage stage) {
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
    }

    private static <T extends Node> T only(Node root, Class<T> type) {
        List<T> matches = descendants(root).stream().filter(type::isInstance).map(type::cast).toList();
        assertEquals(1, matches.size(), "Expected one " + type.getSimpleName());
        return matches.getFirst();
    }

    private static List<Node> descendants(Node root) {
        List<Node> nodes = new ArrayList<>();
        nodes.add(root);
        if (root instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable()) nodes.addAll(descendants(child));
        return nodes;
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
            // Another test started the process-wide JavaFX toolkit.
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
}
