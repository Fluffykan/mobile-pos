package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;

/** Rendered History preview contract: HIST-PREVIEW-001 through HIST-PREVIEW-005. */
class HistoryReceiptPreviewTest {
    @TempDir(factory = WorkspaceTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;

    public static final class WorkspaceTempDirFactory implements TempDirFactory {
        @Override public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context)
                throws Exception {
            Path parent = Path.of("build", "test-tmp");
            Files.createDirectories(parent);
            return Files.createTempDirectory(parent, "history-preview-");
        }
    }

    @BeforeAll static void startToolkit() throws Exception {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                ready.complete(null);
            });
            ready.get(15, TimeUnit.SECONDS);
        } catch (IllegalStateException alreadyRunning) {
            fx(() -> null);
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

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneId.systemDefault());
    }

    private static SaleLine line(String barcode, String name) {
        return new SaleLine(barcode, name, new BigDecimal("10.00"), 1);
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

    private static Bounds sceneBounds(Node node) {
        return node.localToScene(node.getBoundsInLocal());
    }

    private static void layout(Stage stage) {
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
    }

    private static Tab history(TabPane tabs) {
        Tab tab = tabs.getTabs().stream().filter(candidate -> "History".equals(candidate.getText()))
                .findFirst().orElseThrow();
        tabs.getSelectionModel().select(tab);
        return tab;
    }

    private static int indexOf(ListView<?> list, String saleId) {
        for (int i = 0; i < list.getItems().size(); i++)
            if (((CompletedSale) list.getItems().get(i)).id().equals(saleId)) return i;
        throw new AssertionError("Sale missing from History: " + saleId);
    }

    private static final class Screen implements AutoCloseable {
        private final String previousHome;
        private final Stage stage;
        private final TabPane tabs;

        Screen(Path home) throws Exception {
            previousHome = System.getProperty("user.home");
            System.setProperty("user.home", home.toString());
            stage = fx(Stage::new);
            fx(() -> { new PosApplication().start(stage); return null; });
            tabs = (TabPane) stage.getScene().getRoot();
        }

        @Override public void close() throws Exception {
            fx(() -> { stage.close(); return null; });
            System.setProperty("user.home", previousHome);
        }
    }

    private static void assertFullHeight(SplitPane split, TextArea receipt, ListView<?> list) {
        Node right = split.getItems().get(1);
        Bounds pane = sceneBounds(right), area = sceneBounds(receipt), rows = sceneBounds(list);
        assertTrue(rows.getHeight() > 100, "History list must remain usable");
        assertTrue(area.getHeight() >= pane.getHeight() * 0.60,
                "Receipt must fill most of the right pane below its heading");
        double bottomGap = pane.getMaxY() - area.getMaxY();
        assertTrue(bottomGap <= 30,
                "Receipt must reach the bottom of the right pane instead of leaving empty space; gap="
                        + bottomGap + ", pane=" + pane + ", receipt=" + area);
        assertTrue(area.getMinY() > pane.getMinY(), "Receipt heading must have room above the text");
        assertTrue(area.getMaxY() <= pane.getMaxY() + 2, "Receipt must not extend past its pane");
    }

    @Test // HIST-PREVIEW-001, HIST-PREVIEW-002, HIST-PREVIEW-005
    void emptyAndSelectedReceiptFillRightPaneAtDefaultAndMinimumSizes() throws Exception {
        Path home = directory.resolve("layout-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        Files.createDirectories(db.getParent());
        CompletedSale sale = new PosRepository(db, at("2026-12-01T09:00:00Z"))
                .complete(List.of(line("A", "Apples")), "Cash");

        try (Screen screen = new Screen(home)) {
            fx(() -> {
                Node root = history(screen.tabs).getContent();
                SplitPane split = only(root, SplitPane.class);
                TextArea receipt = only(root, TextArea.class);
                ListView<?> list = only(root, ListView.class);
                layout(screen.stage);
                assertTrue(receipt.getText().isBlank(), "No selection must have no stale receipt");
                assertFullHeight(split, receipt, list);
                list.getSelectionModel().select(indexOf(list, sale.id()));
                layout(screen.stage);
                assertTrue(receipt.getText().contains("Apples"));
                assertFullHeight(split, receipt, list);

                screen.stage.setWidth(820);
                screen.stage.setHeight(560);
                layout(screen.stage);
                assertFullHeight(split, receipt, list);
                split.setDividerPositions(0.40);
                layout(screen.stage);
                assertFullHeight(split, receipt, list);

                screen.stage.setWidth(1150);
                screen.stage.setHeight(760);
                layout(screen.stage);
                assertFullHeight(split, receipt, list);
                assertTrue(sceneBounds(receipt).getHeight() > 300,
                        "Receipt preview must grow again when the window grows");
                return null;
            });
        }
    }

    @Test // HIST-PREVIEW-002, HIST-PREVIEW-003
    void longPayNowReceiptScrollsAndKeepsQrReachableAtMinimumSize() throws Exception {
        Path home = directory.resolve("long-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        Files.createDirectories(db.getParent());
        PosRepository repo = new PosRepository(db, at("2026-12-01T09:00:00Z"));
        repo.saveSetting("paynow_uen", "201912345Z");
        List<SaleLine> lines = new ArrayList<>();
        for (int i = 0; i < 40; i++) lines.add(line("L" + i, "Item " + i));
        CompletedSale sale = repo.complete(lines, "Paynow QR");

        try (Screen screen = new Screen(home)) {
            fx(() -> {
                screen.stage.setWidth(820);
                screen.stage.setHeight(560);
                Node root = history(screen.tabs).getContent();
                ListView<?> list = only(root, ListView.class);
                TextArea receipt = only(root, TextArea.class);
                SplitPane split = only(root, SplitPane.class);
                list.getSelectionModel().select(indexOf(list, sale.id()));
                layout(screen.stage);
                assertTrue(receipt.getText().contains("Item 39"));
                assertTrue(receipt.getText().contains("TOTAL"));
                assertTrue(receipt.getText().contains("Payment: Paynow QR"));
                ScrollBar vertical = receipt.lookupAll(".scroll-bar").stream()
                        .filter(ScrollBar.class::isInstance).map(ScrollBar.class::cast)
                        .filter(bar -> bar.getOrientation() == javafx.geometry.Orientation.VERTICAL)
                        .findFirst().orElseThrow();
                assertTrue(vertical.getMax() > vertical.getMin(), "Long receipt must have a scroll range");
                vertical.setValue(vertical.getMax());
                assertEquals(vertical.getMax(), vertical.getValue(), 0.001,
                        "Cashier must be able to scroll to the final totals and payment line");

                ImageView qr = only(root, ImageView.class);
                assertNotNull(qr.getImage(), "Eligible sale must show a QR");
                assertEquals(qr.getFitWidth(), qr.getFitHeight(), 0.5, "QR must stay square");
                ScrollPane previewScroll = descendants(split.getItems().get(1)).stream()
                        .filter(ScrollPane.class::isInstance).map(ScrollPane.class::cast)
                        .filter(scroll -> scroll.getContent() == qr.getParent())
                        .findFirst().orElseThrow();
                assertTrue(previewScroll.getVmax() > previewScroll.getVmin(),
                        "The right-side preview must scroll to reach the QR after a long receipt");
                previewScroll.setVvalue(previewScroll.getVmax());
                layout(screen.stage);
                Bounds pane = sceneBounds(split.getItems().get(1));
                Bounds code = sceneBounds(qr);
                assertTrue(code.getMinY() >= pane.getMinY() - 2 && code.getMaxY() <= pane.getMaxY() + 2,
                        "QR must be reachable by scrolling the right preview at minimum size; pane="
                                + pane + ", QR=" + code);
                assertTrue(sceneBounds(receipt).getMaxY() <= code.getMinY() + 1,
                        "QR must follow the receipt text without overlap");
                return null;
            });
        }
    }

    @Test // HIST-PREVIEW-004, HIST-PREVIEW-005
    void previewFollowsVisibleHighlightAndClearsReceiptAndQrWhenFilteredOut() throws Exception {
        Path home = directory.resolve("selection-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        Files.createDirectories(db.getParent());
        PosRepository firstRepo = new PosRepository(db, at("2026-12-01T09:00:00Z"));
        firstRepo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale paynow = firstRepo.complete(List.of(line("A", "Apples")), "Paynow QR");
        CompletedSale cash = new PosRepository(db, at("2026-12-03T09:00:00Z"))
                .complete(List.of(line("B", "Bananas")), "Cash");

        try (Screen screen = new Screen(home)) {
            fx(() -> {
                Node root = history(screen.tabs).getContent();
                ListView<?> list = only(root, ListView.class);
                TextArea receipt = only(root, TextArea.class);
                ImageView qr = only(root, ImageView.class);
                TextField search = descendants(root).stream().filter(TextField.class::isInstance)
                        .map(TextField.class::cast)
                        .filter(field -> "Search receipt number".equals(field.getPromptText()))
                        .findFirst().orElseThrow();
                List<DatePicker> dates = descendants(root).stream().filter(DatePicker.class::isInstance)
                        .map(DatePicker.class::cast).toList();
                assertTrue(receipt.getText().isBlank());
                assertNull(qr.getImage());

                list.getSelectionModel().select(indexOf(list, paynow.id()));
                assertTrue(receipt.getText().contains("Apples"));
                assertNotNull(qr.getImage());
                search.setText(paynow.receiptNumber());
                assertNotNull(list.getSelectionModel().getSelectedItem());
                assertTrue(receipt.getText().contains("Apples"));
                search.clear();
                layout(screen.stage);
                ListCell<?> cashCell = list.lookupAll(".list-cell").stream()
                        .filter(ListCell.class::isInstance).map(node -> (ListCell<?>) node)
                        .filter(cell -> cash.equals(cell.getItem())).findFirst().orElseThrow();
                CheckBox check = only(cashCell.getGraphic(), CheckBox.class);
                check.fire();
                assertEquals(paynow.id(), ((CompletedSale) list.getSelectionModel().getSelectedItem()).id(),
                        "Deletion checkbox must not change highlighted receipt");
                assertTrue(receipt.getText().contains("Apples"));
                dates.getFirst().setValue(LocalDate.of(2026, 12, 2));
                assertNull(list.getSelectionModel().getSelectedItem());
                assertTrue(receipt.getText().isBlank());
                assertNull(qr.getImage());
                dates.getFirst().setValue(null);
                list.getSelectionModel().select(indexOf(list, cash.id()));
                assertTrue(receipt.getText().contains("Bananas"));
                assertNull(qr.getImage());
                list.getSelectionModel().clearSelection();
                assertTrue(receipt.getText().isBlank());
                assertNull(qr.getImage());
                return null;
            });
        }
        assertEquals(2, new PosRepository(db).listSales().size(),
                "Preview and filter changes must not alter saved sales");
    }
}
