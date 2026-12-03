package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.event.ActionEvent;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;

/** Observable screen contract for POS-UI-005/006/008/009/011/012/013/014/015. */
class PosUiRefreshTest {
    @TempDir(factory = WorkspaceTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;

    public static final class WorkspaceTempDirFactory implements TempDirFactory {
        @Override public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context)
                throws Exception {
            Path parent = Path.of("build", "test-tmp");
            java.nio.file.Files.createDirectories(parent);
            return java.nio.file.Files.createTempDirectory(parent, "pos-ui-");
        }
    }

    @BeforeAll
    static void startToolkit() throws Exception {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        Runnable verifyFxThread = () -> {
            try {
                assertTrue(Platform.isFxApplicationThread(), "JavaFX setup must run on the application thread");
                Platform.setImplicitExit(false);
                ready.complete(null);
            } catch (Throwable failure) {
                ready.completeExceptionally(failure);
            }
        };
        try {
            Platform.startup(verifyFxThread);
        } catch (IllegalStateException alreadyStarted) {
            if (!"Toolkit already initialized".equals(alreadyStarted.getMessage())) {
                throw alreadyStarted;
            }
            Platform.runLater(verifyFxThread);
        }
        ready.get(15, TimeUnit.SECONDS);
    }

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneId.systemDefault());
    }

    private static SaleLine line(String code, String name) {
        return new SaleLine(code, name, new BigDecimal("10.00"), 1);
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
        List<Node> nodes = new ArrayList<>();
        nodes.add(root);
        if (root instanceof Parent parent)
            for (Node child : parent.getChildrenUnmodifiable()) nodes.addAll(descendants(child));
        return nodes;
    }

    private static <T extends Node> List<T> nodes(Node root, Class<T> type) {
        return descendants(root).stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static <T extends Node> T only(Node root, Class<T> type) {
        List<T> found = nodes(root, type);
        assertEquals(1, found.size(), "Expected one " + type.getSimpleName());
        return found.getFirst();
    }

    private static TextField field(Node root, String prompt) {
        return nodes(root, TextField.class).stream()
                .filter(input -> prompt.equals(input.getPromptText())).findFirst().orElseThrow();
    }

    private static Button button(Node root, String label) {
        return nodes(root, Button.class).stream()
                .filter(candidate -> label.equals(candidate.getText())).findFirst().orElseThrow();
    }

    private static Tab select(TabPane tabs, String name) {
        Tab tab = tabs.getTabs().stream().filter(candidate -> name.equals(candidate.getText()))
                .findFirst().orElseThrow();
        tabs.getSelectionModel().select(tab);
        return tab;
    }

    private static void checkVisibleRow(ListView<?> list, Object row) {
        list.applyCss();
        list.layout();
        ListCell<?> cell = list.lookupAll(".list-cell").stream()
                .filter(ListCell.class::isInstance).map(node -> (ListCell<?>) node)
                .filter(candidate -> row.equals(candidate.getItem())).findFirst().orElseThrow();
        CheckBox check = only(cell.getGraphic(), CheckBox.class);
        check.fire();
    }

    private static String labels(Node root) {
        return nodes(root, Label.class).stream().map(Label::getText)
                .filter(text -> text != null).reduce("", (a, b) -> a + "\n" + b);
    }

    private static String fireAndCloseDialog(Button action, String expectedTitle, ButtonType response)
            throws Exception {
        CompletableFuture<Void> actionDone = new CompletableFuture<>();
        Platform.runLater(() -> {
            try { action.fire(); actionDone.complete(null); }
            catch (Throwable error) { actionDone.completeExceptionally(error); }
        });
        Stage dialog = fx(() -> Window.getWindows().stream().filter(Stage.class::isInstance)
                .map(Stage.class::cast).filter(window -> expectedTitle.equals(window.getTitle()))
                .findFirst().orElseThrow(() -> new AssertionError("Expected dialog: " + expectedTitle)));
        String prompt = fx(() -> ((DialogPane) dialog.getScene().getRoot()).getContentText());
        fx(() -> {
            ((Button) ((DialogPane) dialog.getScene().getRoot()).lookupButton(response)).fire();
            return null;
        });
        actionDone.get(10, TimeUnit.SECONDS);
        return prompt;
    }

    private static final class Screen implements AutoCloseable {
        private final String priorHome;
        private final Stage stage;
        private final TabPane tabs;
        private final PosApplication app;

        Screen(Path home) throws Exception {
            priorHome = System.getProperty("user.home");
            System.setProperty("user.home", home.toString());
            stage = fx(Stage::new);
            app = new PosApplication();
            fx(() -> { app.start(stage); return null; });
            tabs = (TabPane) stage.getScene().getRoot();
        }

        void useCatalogFixture(Map<String, Product> products, Path database) throws Exception {
            fx(() -> {
                try {
                    Field catalog = PosApplication.class.getDeclaredField("catalog");
                    catalog.setAccessible(true);
                    catalog.set(app, products);
                    Field service = PosApplication.class.getDeclaredField("service");
                    service.setAccessible(true);
                    service.set(app, new SaleService(new PosRepository(database), products));
                    Method refresh = PosApplication.class.getDeclaredMethod("refresh");
                    refresh.setAccessible(true);
                    refresh.invoke(app);
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError("Could not prepare loaded-catalog screen fixture", failure);
                }
                return null;
            });
        }

        @Override public void close() throws Exception {
            fx(() -> { stage.close(); return null; });
            System.setProperty("user.home", priorHome);
        }
    }

    @Test // SDE-01, SDE-02, SDE-03, SDE-04, SDE-05, SDE-06, SDE-07, SDE-09
    void loadedCheckoutProcessesBothModesWithVisibleFeedbackAndReadyInput() throws Exception {
        Path home = directory.resolve("loaded-backup-home");
        Path database = home.resolve(".warehouse-sale-pos/pos.db");
        java.nio.file.Files.createDirectories(database.getParent());
        Map<String, Product> products = Map.of(
                "030985021004", new Product("Cream", new BigDecimal("2.25"), "030985021004"),
                "8856891002201-5KG", new Product("Hyphen example", new BigDecimal("6.00"), "8856891002201-5KG"),
                "6970541709028W", new Product("Letter example", new BigDecimal("5.00"), "6970541709028W"),
                "9335153000098", new Product("First collision", new BigDecimal("3.00"), "9335153000098"),
                "9338598000098", new Product("Second collision", new BigDecimal("4.00"), "9338598000098"));
        PosRepository repository = new PosRepository(database);

        try (Screen screen = new Screen(home)) {
            screen.useCatalogFixture(products, database);
            Node checkout = fx(() -> select(screen.tabs, "Checkout").getContent());
            TextField entry = fx(() -> field(checkout, "Scan barcode and press Enter"));
            ToggleButton mode = fx(() -> only(checkout, ToggleButton.class));
            assertFalse(fx(entry::isDisabled));

            fx(() -> { entry.setText("021004"); entry.fireEvent(new ActionEvent()); return null; });
            assertTrue(repository.loadActive().isEmpty(), "Default mode must reject a mere suffix");
            assertTrue(fx(() -> labels(checkout).contains("No matching product")));
            assertEquals("", fx(entry::getText));
            assertTrue(fx(entry::isFocused));

            fx(() -> { entry.setText("partly typed"); mode.fire(); return null; });
            assertEquals("", fx(entry::getText));
            assertTrue(fx(() -> mode.getText().toLowerCase().contains("char")));
            assertTrue(fx(() -> entry.getPromptText().toLowerCase().contains("char")));
            assertTrue(fx(entry::isFocused));

            fx(() -> { entry.setText("021004"); entry.fireEvent(new ActionEvent()); return null; });
            assertEquals(1, repository.loadActive().size());
            assertEquals("030985021004", repository.loadActive().getFirst().barcode());
            assertTrue(fx(() -> labels(checkout).toLowerCase().contains("last six characters")));
            assertEquals("", fx(entry::getText));
            assertTrue(fx(entry::isFocused));

            List<SaleLine> beforeFailure = repository.loadActive();
            try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE TRIGGER fail_ui_backup_insert BEFORE INSERT ON active_items "
                        + "BEGIN SELECT RAISE(ABORT, 'injected save failure'); END");
            }
            fx(() -> { entry.setText("021004"); entry.fireEvent(new ActionEvent()); return null; });
            assertEquals(beforeFailure, repository.loadActive());
            assertTrue(fx(() -> labels(checkout).contains("Could not save this item")));
            assertEquals("021004", fx(entry::getText), "A failed save leaves the entry available for retry");
            assertTrue(fx(entry::isFocused));
            try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
                 Statement statement = connection.createStatement()) {
                statement.execute("DROP TRIGGER fail_ui_backup_insert");
            }
            fx(() -> { entry.fireEvent(new ActionEvent()); return null; });
            assertEquals(2, repository.loadActive().getFirst().quantity());
            assertEquals("", fx(entry::getText));
            assertTrue(fx(entry::isFocused));

            for (String rejected : List.of("12345", "1234567", "999999", "000098", "01-5kg")) {
                List<SaleLine> before = repository.loadActive();
                fx(() -> { entry.setText(rejected); entry.fireEvent(new ActionEvent()); return null; });
                assertEquals(before, repository.loadActive(), rejected);
                assertEquals("", fx(entry::getText));
                assertTrue(fx(entry::isFocused));
                String feedback = fx(() -> labels(checkout).toLowerCase());
                if (rejected.length() != 6) {
                    assertTrue(feedback.contains("six barcode characters"), rejected);
                } else if ("000098".equals(rejected)) {
                    assertTrue(feedback.contains("more than one product"), rejected);
                } else {
                    assertTrue(feedback.contains("no product found"), rejected);
                }
            }
            fx(() -> { entry.setText("999999"); entry.fireEvent(new ActionEvent()); return null; });
            assertTrue(fx(() -> labels(checkout).contains("No product found")));
            fx(() -> { entry.setText("12345"); entry.fireEvent(new ActionEvent()); return null; });
            assertTrue(fx(() -> labels(checkout).toLowerCase().contains("six barcode characters")));
            fx(() -> { entry.setText("01-5KG"); entry.fireEvent(new ActionEvent()); return null; });
            fx(() -> { entry.setText("09028W"); entry.fireEvent(new ActionEvent()); return null; });
            assertEquals(List.of("030985021004", "8856891002201-5KG", "6970541709028W"),
                    repository.loadActive().stream().map(SaleLine::barcode).toList());

            fx(() -> { mode.fire(); entry.setText("030985021004"); entry.fireEvent(new ActionEvent()); return null; });
            assertTrue(fx(() -> mode.getText().toLowerCase().contains("char")));
            assertEquals(3, repository.loadActive().getFirst().quantity());
            assertTrue(fx(entry::isFocused));
        }
    }

    @Test // SDE-01, SDE-03, SDE-08, SDE-09
    void checkoutModeToggleShowsExpectedEntryCueAndPreservesRestoredSale() throws Exception {
        Path home = directory.resolve("backup-mode-home");
        Path database = home.resolve(".warehouse-sale-pos/pos.db");
        java.nio.file.Files.createDirectories(database.getParent());
        PosRepository repository = new PosRepository(database);
        repository.saveActive(List.of(line("030985021004", "Cream")));
        List<SaleLine> original = repository.loadActive();

        try (Screen screen = new Screen(home)) {
            Node checkout = fx(() -> select(screen.tabs, "Checkout").getContent());
            fx(() -> {
                ToggleButton mode = only(checkout, ToggleButton.class);
                TextField entry = field(checkout, "Scan barcode and press Enter");
                assertFalse(mode.isSelected(), "Full barcode must be the startup mode");
                assertTrue(mode.getText().toLowerCase().contains("char"));
                assertTrue(entry.isDisabled(), "No catalog leaves full-barcode entry unavailable");
                assertTrue(nodes(checkout, Label.class).stream()
                        .anyMatch(label -> "Barcode".equals(label.getText())));
                entry.setText("partly typed barcode");
                mode.fire();
                assertTrue(mode.isSelected());
                assertTrue(mode.getText().toLowerCase().contains("char"));
                assertEquals("", entry.getText());
                assertTrue(entry.getPromptText().toLowerCase().contains("6 characters"));
                assertTrue(entry.isDisabled(), "No catalog leaves backup entry unavailable");
                assertTrue(nodes(checkout, Label.class).stream()
                        .anyMatch(label -> label.getText().toLowerCase().contains("6 barcode characters")));
                entry.setText("123");
                mode.fire();
                assertFalse(mode.isSelected());
                assertTrue(mode.getText().toLowerCase().contains("char"));
                assertEquals("", entry.getText());
                assertEquals("Scan barcode and press Enter", entry.getPromptText());
                assertTrue(nodes(checkout, Label.class).stream()
                        .anyMatch(label -> "Barcode".equals(label.getText())));
                return null;
            });
            assertEquals(original, repository.loadActive());
        }

        try (Screen restarted = new Screen(home)) {
            Node checkout = fx(() -> select(restarted.tabs, "Checkout").getContent());
            fx(() -> {
                ToggleButton mode = only(checkout, ToggleButton.class);
                assertFalse(mode.isSelected(), "Restart must restore the default mode");
                assertTrue(mode.getText().toLowerCase().contains("char"));
                assertEquals("Scan barcode and press Enter",
                        field(checkout, "Scan barcode and press Enter").getPromptText());
                return null;
            });
            assertEquals(original, repository.loadActive());
        }
    }

    @Test // SDE-01, SDE-09, SDE-10
    void checkoutBarcodeModeToggleStaysBesideInputAtBothSupportedWidths() throws Exception {
        Path home = directory.resolve("barcode-layout-home");
        Path database = home.resolve(".warehouse-sale-pos/pos.db");
        java.nio.file.Files.createDirectories(database.getParent());
        Map<String, Product> products = Map.of("030985021004",
                new Product("Cream", new BigDecimal("2.25"), "030985021004"));

        try (Screen screen = new Screen(home)) {
            screen.useCatalogFixture(products, database);
            Node checkout = fx(() -> select(screen.tabs, "Checkout").getContent());
            fx(() -> {
                TextField entry = field(checkout, "Scan barcode and press Enter");
                ToggleButton mode = only(checkout, ToggleButton.class);
                assertInstanceOf(HBox.class, entry.getParent(), "Barcode input needs one horizontal input row");
                HBox row = (HBox) entry.getParent();
                assertSame(row, mode.getParent(), "Toggle must share the barcode input row");
                assertEquals(List.of(entry, mode), row.getChildren(),
                        "Toggle must immediately follow the field without an intervening control");
                assertTrue(row.getSpacing() >= 8 && row.getSpacing() <= 12,
                        "Input row should use the checkout control spacing");
                assertTrue(mode.getStyleClass().contains("barcode-mode-toggle"),
                        "Toggle needs the checkout control styling");
                screen.tabs.applyCss();
                assertEquals(button(checkout, "Select product workbook…").getFont().getFamily(),
                        mode.getFont().getFamily(), "Toggle should use the application's control typeface");
                assertEquals(button(checkout, "Select product workbook…")
                                .getBackground().getFills().getFirst().getRadii(),
                        mode.getBackground().getFills().getFirst().getRadii(),
                        "Toggle corners should match other application buttons");

                for (double windowWidth : new double[] {1050, 820}) {
                    screen.stage.setWidth(windowWidth);
                    screen.tabs.applyCss();
                    screen.tabs.layout();
                    assertFalse(mode.isSelected());
                    Bounds fullRow = row.localToScene(row.getBoundsInLocal());
                    Bounds fullField = entry.localToScene(entry.getBoundsInLocal());
                    Bounds fullToggle = mode.localToScene(mode.getBoundsInLocal());
                    Object fullColor = mode.getBackground().getFills().getFirst().getFill();
                    assertScanRowVisible(screen.stage, entry, mode, fullField, fullToggle);

                    entry.setText("unfinished scan");
                    mode.fire();
                    screen.tabs.applyCss();
                    screen.tabs.layout();
                    assertTrue(mode.isSelected());
                    assertEquals("", entry.getText(), "Mode change clears the shared input");
                    assertTrue(entry.getPromptText().toLowerCase().contains("6 characters"));
                    Bounds suffixRow = row.localToScene(row.getBoundsInLocal());
                    Bounds suffixField = entry.localToScene(entry.getBoundsInLocal());
                    Bounds suffixToggle = mode.localToScene(mode.getBoundsInLocal());
                    assertScanRowVisible(screen.stage, entry, mode, suffixField, suffixToggle);
                    assertEquals(fullToggle.getWidth(), suffixToggle.getWidth(), 0.5,
                            "Toggle width must not change with mode");
                    assertEquals(fullToggle.getHeight(), suffixToggle.getHeight(), 0.5,
                            "Toggle height must not change with mode");
                    assertEquals(fullRow.getMinX(), suffixRow.getMinX(), 0.5);
                    assertEquals(fullRow.getMinY(), suffixRow.getMinY(), 0.5,
                            "Input row must not jump when mode changes");
                    assertEquals(fullField.getMinX(), suffixField.getMinX(), 0.5);
                    assertEquals(fullField.getWidth(), suffixField.getWidth(), 0.5,
                            "Changing modes must not resize the adjacent input");
                    assertNotEquals(fullColor, mode.getBackground().getFills().getFirst().getFill(),
                            "Selected mode needs a visible color cue");

                    mode.fire();
                    screen.tabs.applyCss();
                    screen.tabs.layout();
                    assertFalse(mode.isSelected());
                    assertEquals("Scan barcode and press Enter", entry.getPromptText());
                }
                return null;
            });
        }
    }

    private static void assertScanRowVisible(Stage stage, TextField entry, ToggleButton mode,
                                             Bounds fieldBounds, Bounds toggleBounds) {
        assertTrue(entry.isVisible() && mode.isVisible());
        assertFalse(entry.isDisabled(), "Loaded catalog must leave the field usable");
        assertFalse(mode.isDisabled(), "Mode toggle must remain usable");
        assertTrue(fieldBounds.getWidth() >= 300, "Minimum-width window needs a usable scan field");
        assertTrue(toggleBounds.getWidth() > 0 && toggleBounds.getHeight() > 0);
        assertTrue(toggleBounds.getMinX() >= fieldBounds.getMaxX(),
                "Toggle must render to the right of the input");
        assertEquals(fieldBounds.getMinY() + fieldBounds.getHeight() / 2,
                toggleBounds.getMinY() + toggleBounds.getHeight() / 2, 1,
                "Both controls must share the same visual row");
        assertTrue(fieldBounds.getMinX() >= 0 && toggleBounds.getMaxX() <= stage.getScene().getWidth() + 1,
                "Input and toggle must fit inside the window");
    }

    @Test // POS-UI-005, POS-UI-006
    void stashPreviewTracksVisibleHighlightAcrossSearchEdits() throws Exception {
        Path home = directory.resolve("stash-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        java.nio.file.Files.createDirectories(db.getParent());
        PosRepository repo = new PosRepository(db, at("2026-12-01T09:00:00Z"));
        repo.saveActive(List.of(line("A", "Apples")));
        String firstId = repo.stashActive();
        repo.saveActive(List.of(line("B", "Bananas")));
        String secondId = repo.stashActive();

        try (Screen screen = new Screen(home)) {
            Node root = fx(() -> select(screen.tabs, "Stashed sales").getContent());
            fx(() -> {
                ListView<?> list = only(root, ListView.class);
                TextArea preview = only(root, TextArea.class);
                TextField search = field(root, "Search stash number");
                assertEquals(2, list.getItems().size());
                list.getSelectionModel().select(list.getItems().stream()
                        .map(StashRecord.class::cast).map(StashRecord::id).toList().indexOf(firstId));
                assertTrue(preview.getText().contains("Apples"));
                assertTrue(labels(root).contains("0 stashes checked"));
                Object highlighted = list.getSelectionModel().getSelectedItem();
                checkVisibleRow(list, highlighted);
                assertEquals(highlighted, list.getSelectionModel().getSelectedItem());
                assertTrue(preview.getText().contains("Apples"));
                search.setText(firstId);
                assertEquals(1, list.getItems().size());
                assertNotNull(list.getSelectionModel().getSelectedItem(), "Visible highlight must survive filtering");
                assertTrue(preview.getText().contains("Apples"));
                search.setText(secondId);
                assertNull(list.getSelectionModel().getSelectedItem(), "Hidden highlight must clear");
                assertTrue(preview.getText().isBlank(), "Hidden preview must clear");
                assertTrue(labels(root).contains("1 stashes checked"));
                assertTrue(labels(root).contains("hidden"));
                assertFalse(button(root, "Resume selected").isDisabled(),
                        "Missing selection must leave Resume available for inline feedback");
                int windows = Window.getWindows().size();
                button(root, "Resume selected").fire();
                assertTrue(labels(root).contains("Select a visible stash to resume."));
                assertEquals(windows, Window.getWindows().size(), "No dialog should open for missing selection");
                return null;
            });
            assertTrue(repo.loadActive().isEmpty(), "Missing selection must not resume a stash");
            assertEquals(2, repo.listStashes().size());
            String checkedScope = fireAndCloseDialog(fx(() -> button(root, "Delete selected")),
                    "Delete stashed sales?", ButtonType.NO);
            assertTrue(checkedScope.contains("checked stashes"));
            assertTrue(checkedScope.contains("hidden"));
            assertEquals(2, repo.listStashes().size(), "Declining must preserve every stash");
            fx(() -> {
                assertTrue(labels(root).contains("1 stashes checked"), "Declining must preserve checked IDs");
                return null;
            });
            String allScope = fireAndCloseDialog(fx(() -> button(root, "Delete all")),
                    "Delete stashed sales?", ButtonType.NO);
            assertTrue(allScope.contains("every saved stash"));
            assertTrue(allScope.contains("regardless of search"));
            assertEquals(2, repo.listStashes().size());
        }
    }

    @Test // POS-UI-008, POS-UI-009
    void historyPreviewTracksVisibleHighlightAcrossSearchAndDateEdits() throws Exception {
        Path home = directory.resolve("history-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        java.nio.file.Files.createDirectories(db.getParent());
        CompletedSale first = new PosRepository(db, at("2026-12-01T09:00:00Z"))
                .complete(List.of(line("A", "Apples")));
        CompletedSale second = new PosRepository(db, at("2026-12-03T09:00:00Z"))
                .complete(List.of(line("B", "Bananas")));

        try (Screen screen = new Screen(home)) {
            fx(() -> {
                Node root = select(screen.tabs, "History").getContent();
                ListView<?> list = only(root, ListView.class);
                TextArea preview = only(root, TextArea.class);
                TextField search = field(root, "Search receipt number");
                List<DatePicker> dates = nodes(root, DatePicker.class);
                assertEquals(2, dates.size());
                list.getSelectionModel().select(list.getItems().stream()
                        .map(CompletedSale.class::cast).map(CompletedSale::id).toList().indexOf(first.id()));
                assertTrue(preview.getText().contains("Apples"));
                assertTrue(labels(root).contains("0 receipts checked"));
                Object highlighted = list.getSelectionModel().getSelectedItem();
                checkVisibleRow(list, highlighted);
                assertEquals(highlighted, list.getSelectionModel().getSelectedItem());
                assertTrue(preview.getText().contains("Apples"));
                search.setText(first.receiptNumber());
                assertNotNull(list.getSelectionModel().getSelectedItem());
                assertTrue(preview.getText().contains("Apples"));
                search.clear();
                dates.get(0).setValue(LocalDate.of(2026, 12, 2));
                assertNull(list.getSelectionModel().getSelectedItem());
                assertTrue(preview.getText().isBlank());
                assertEquals(second.id(), ((CompletedSale) list.getItems().getFirst()).id());
                assertTrue(labels(root).contains("1 receipts checked"));
                assertTrue(labels(root).contains("hidden"));
                assertFalse(button(root, "Print receipt").isDisabled(),
                        "Missing selection must leave Print available for inline feedback");
                int windows = Window.getWindows().size();
                button(root, "Print receipt").fire();
                assertTrue(labels(root).contains("Select a visible receipt to print."));
                assertEquals(windows, Window.getWindows().size(), "No print dialog should open");
                return null;
            });
            assertEquals(2, new PosRepository(db).listSales().size());
        }
    }

    @Test // POS-UI-011, POS-UI-012, POS-UI-013
    void summaryShowsPeriodTotalsAndRecoversFromInvalidRange() throws Exception {
        Path home = directory.resolve("summary-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        java.nio.file.Files.createDirectories(db.getParent());
        new PosRepository(db, at("2020-12-01T09:00:00Z"))
                .complete(List.of(line("A", "Apples")));

        try (Screen screen = new Screen(home)) {
            Node root = fx(() -> select(screen.tabs, "Summary").getContent());
            fx(() -> {
                List<DatePicker> dates = nodes(root, DatePicker.class);
                assertEquals(2, dates.size());
                TableView<?> items = only(root, TableView.class);
                assertTrue(labels(root).contains("$10.90"));
                dates.get(0).setValue(LocalDate.of(2020, 12, 2));
                dates.get(1).setValue(LocalDate.of(2020, 12, 2));
                assertTrue(items.getItems().isEmpty());
                assertTrue(((Label) items.getPlaceholder()).getText().contains("No completed sales"),
                        "Empty period needs an explanatory state");
                assertTrue(labels(root).contains("$0.00"));
                assertFalse(button(root, "Print sales summary").isDisabled());
                assertFalse(button(root, "Export sales report").isDisabled());
                dates.get(1).setValue(LocalDate.of(2020, 12, 1));
                assertTrue(labels(root).toLowerCase().contains("invalid")
                        || labels(root).toLowerCase().contains("before"), "Reversed range needs inline feedback");
                return null;
            });
            String printError = fireAndCloseDialog(fx(() -> button(root, "Print sales summary")),
                    "Invalid date range", ButtonType.OK);
            assertTrue(printError.toLowerCase().contains("before"));
            String exportError = fireAndCloseDialog(fx(() -> button(root, "Export sales report")),
                    "Invalid date range", ButtonType.OK);
            assertTrue(exportError.toLowerCase().contains("before"));
            fx(() -> {
                List<DatePicker> dates = nodes(root, DatePicker.class);
                TableView<?> items = only(root, TableView.class);
                dates.get(0).setValue(LocalDate.of(2020, 12, 1));
                assertEquals(1, items.getItems().size());
                assertTrue(labels(root).contains("01/12/2020"));
                assertTrue(labels(root).contains("$10.90"));
                return null;
            });
        }
    }

    @Test // POS-UI-014, POS-UI-015
    void settingsAddUpdatesListAndRemoveExplainsDisabledState() throws Exception {
        Path home = directory.resolve("settings-home");
        java.nio.file.Files.createDirectories(home);
        try (Screen screen = new Screen(home)) {
            fx(() -> {
                Node root = select(screen.tabs, "Settings").getContent();
                ListView<?> methods = only(root, ListView.class);
                TextField name = field(root, "New payment method");
                Button add = button(root, "Add");
                Button remove = button(root, "Remove selected");
                assertTrue(remove.isDisabled());
                assertTrue(labels(root).toLowerCase().contains("select"));
                name.setText("Voucher");
                add.fire();
                assertTrue(methods.getItems().contains("Voucher"));
                methods.getSelectionModel().select(methods.getItems().indexOf("Voucher"));
                assertFalse(remove.isDisabled());
                return null;
            });
        }
    }

    @Test // PAYNOW-001, PAYNOW-002, PAYNOW-005, PAYNOW-006, PAYNOW-007, PAYNOW-009
    void paynowSettingFeedbackAndHistoryPreviewFollowSavedSaleSnapshot() throws Exception {
        Path home = directory.resolve("paynow-home");
        Path db = home.resolve(".warehouse-sale-pos/pos.db");
        java.nio.file.Files.createDirectories(db.getParent());
        PosRepository repo = new PosRepository(db);
        CompletedSale noUen = repo.complete(List.of(line("A", "Earlier")), "Paynow QR");
        CompletedSale cashNoUen = repo.complete(List.of(line("C", "Cash earlier")), "Cash");
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale configured = repo.complete(List.of(line("B", "Later")), "Paynow QR");
        CompletedSale nets = repo.complete(List.of(line("N", "NETS later")), "NETS");
        CompletedSale zeroTotal = repo.complete(List.of(new SaleLine("Z", "Free", BigDecimal.ZERO, 1)), "Paynow QR");
        CompletedSale zeroCash = repo.complete(List.of(new SaleLine("F", "Free cash", BigDecimal.ZERO, 1)), "Cash");
        repo.deletePaymentMethod("Paynow QR");
        repo.saveSetting("company_name", "Current Warehouse Header");

        try (Screen screen = new Screen(home)) {
            fx(() -> {
                Node settings = select(screen.tabs, "Settings").getContent();
                TextField uen = field(settings, "Singapore UEN");
                assertEquals("201912345Z", uen.getText());
                assertTrue(labels(settings).contains("PayNow UEN"));
                assertTrue(labels(settings).contains("cannot verify registration"));
                uen.setText("invalid!");
                button(settings, "Save PayNow UEN").fire();
                assertTrue(labels(settings).toLowerCase().contains("valid singapore uen"));
                assertEquals("201912345Z", new PosRepository(db).getSetting("paynow_uen"));
                uen.setText(" ");
                button(settings, "Save PayNow UEN").fire();
                assertEquals("", new PosRepository(db).getSetting("paynow_uen"));
                assertTrue(labels(settings).contains("disabled for future sales"));
                return null;
            });
            fx(() -> {
                Node history = select(screen.tabs, "History").getContent();
                ListView<?> list = only(history, ListView.class);
                list.getSelectionModel().select(list.getItems().stream().map(CompletedSale.class::cast)
                        .map(CompletedSale::id).toList().indexOf(configured.id()));
                assertTrue(nodes(history, ImageView.class).stream().anyMatch(view -> view.getImage() != null));
                assertTrue(labels(history).contains("payment is not verified here"));
                assertTrue(only(history, TextArea.class).getText().contains("Current Warehouse Header"));
                for (CompletedSale ineligible : List.of(cashNoUen, nets, zeroCash)) {
                    list.getSelectionModel().select(list.getItems().stream().map(CompletedSale.class::cast)
                            .map(CompletedSale::id).toList().indexOf(ineligible.id()));
                    assertTrue(nodes(history, ImageView.class).stream().allMatch(view -> view.getImage() == null));
                    assertFalse(labels(history).contains("no UEN was configured"));
                    assertFalse(labels(history).contains("No PayNow payment due"));
                }
                list.getSelectionModel().select(list.getItems().stream().map(CompletedSale.class::cast)
                        .map(CompletedSale::id).toList().indexOf(noUen.id()));
                assertTrue(nodes(history, ImageView.class).stream().allMatch(view -> view.getImage() == null));
                assertTrue(labels(history).contains("no UEN was configured"));
                list.getSelectionModel().select(list.getItems().stream().map(CompletedSale.class::cast)
                        .map(CompletedSale::id).toList().indexOf(zeroTotal.id()));
                assertTrue(nodes(history, ImageView.class).stream().allMatch(view -> view.getImage() == null));
                assertTrue(labels(history).contains("No PayNow payment due"));
                return null;
            });
        }
        try (Screen restarted = new Screen(home)) {
            fx(() -> {
                Node settings = select(restarted.tabs, "Settings").getContent();
                assertEquals("", field(settings, "Singapore UEN").getText());
                return null;
            });
        }
    }
}
