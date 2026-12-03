package com.warehousesale.pos;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.*;
import javafx.geometry.*;
import javafx.print.PrinterJob;
import javafx.print.PageLayout;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.*;
import javafx.scene.text.Text;
import javafx.scene.text.Font;
import javafx.scene.Group;
import javafx.stage.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

/** Offline JavaFX checkout application. */
public final class PosApplication extends Application {
    private PosRepository repository; private SalesStatistics statistics; private SaleService service;
    private Map<String,Product> catalog=Map.of(); private Path source; private TableView<SaleLine> table;
    private Label catalogStatus, message, subtotal, gst, total, scanLabel; private TextField scan; private ToggleButton lastSixMode; private Button completionButton; private Stage stage; private Tab checkoutTab; private TabPane tabPane;
    @Override public void start(Stage primaryStage) {
        stage=primaryStage;
        try { Path dir=Path.of(System.getProperty("user.home"),".warehouse-sale-pos");Files.createDirectories(dir);repository=new PosRepository(dir.resolve("pos.db"));statistics=new SalesStatistics(repository);service=new SaleService(repository,catalog); }
        catch(Exception e){alert("Database error",e.getMessage());return;}
        checkoutTab=checkoutTab();tabPane=new TabPane(checkoutTab,stashTab(),historyTab(),statsTab(),settingsTab());tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Scene scene=new Scene(tabPane,1050,700);
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/com/warehousesale/pos/pos.css")).toExternalForm());
        stage.setMinWidth(820);stage.setMinHeight(560);stage.setTitle("Warehouse Sale POS");stage.setScene(scene);stage.show();refresh();
    }
    private Tab checkoutTab(){
        Tab tab=new Tab("Checkout");tab.setOnSelectionChanged(e->{if(tab.isSelected())focusScanner();});BorderPane root=new BorderPane();root.getStyleClass().add("page");VBox top=new VBox(8);top.getStyleClass().add("checkout-header");top.setPadding(new Insets(12));top.getChildren().add(sectionHeading("Checkout"));Button choose=new Button("Select product workbook…");choose.setOnAction(e->chooseCatalog());catalogStatus=new Label("No product workbook loaded. Select an Excel workbook to enable scanning.");catalogStatus.getStyleClass().add("muted-text");catalogStatus.setMaxWidth(460);catalogStatus.setTextOverrun(OverrunStyle.ELLIPSIS);FlowPane topRow=actionBar(choose,catalogStatus);top.getChildren().add(topRow);
        lastSixMode=new ToggleButton("Last 6 characters");lastSixMode.getStyleClass().add("barcode-mode-toggle");lastSixMode.setAccessibleText("Toggle last-six-character barcode entry mode");lastSixMode.setOnAction(e->{scan.clear();updateScanCue();focusScanner();});scanLabel=new Label();scan=new TextField();scan.getStyleClass().add("scan-field");scan.setOnAction(e->submitScan());scan.setDisable(catalog.isEmpty());HBox inputMode=new HBox(10,scan,lastSixMode);inputMode.setAlignment(Pos.CENTER_LEFT);HBox.setHgrow(scan,Priority.ALWAYS);scan.setMaxWidth(Double.MAX_VALUE);updateScanCue();top.getChildren().addAll(scanLabel,inputMode);root.setTop(top);
        table=new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        TableColumn<SaleLine,String> name=new TableColumn<>("Product");
        name.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(v.getValue().name()));
        name.setPrefWidth(220);
        TableColumn<SaleLine,String> barcode=new TableColumn<>("Barcode");
        barcode.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(v.getValue().barcode()));
        barcode.setPrefWidth(120);
        TableColumn<SaleLine,String> price=new TableColumn<>("Unit price");
        price.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(money(v.getValue().unitPrice())));
        price.setPrefWidth(90);
        TableColumn<SaleLine,SaleLine> qty=new TableColumn<>("Quantity");
        qty.setCellValueFactory(v->new javafx.beans.property.SimpleObjectProperty<>(v.getValue()));
        qty.setCellFactory(v->quantityCell());
        qty.setPrefWidth(155);
        TableColumn<SaleLine,String> lineTotal=new TableColumn<>("Line total");
        lineTotal.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(money(v.getValue().lineTotal())));
        lineTotal.setPrefWidth(100);
        TableColumn<SaleLine,SaleLine> remove=new TableColumn<>("Remove");
        remove.setCellValueFactory(v->new javafx.beans.property.SimpleObjectProperty<>(v.getValue()));
        remove.setCellFactory(v->new TableCell<>() {
            private final Button button=new Button("×");
            {button.getStyleClass().add("icon-danger");button.setAccessibleText("Remove item");button.setOnAction(e->{SaleLine line=getItem();if(line!=null){service.remove(line.barcode());message.setText("Item removed");refresh();focusScanner();}});}
            @Override protected void updateItem(SaleLine line,boolean empty){super.updateItem(line,empty);setGraphic(empty?null:button);}
        });
        remove.setPrefWidth(65);
        table.getColumns().addAll(name,barcode,price,qty,lineTotal,remove);
        root.setCenter(table);

        VBox bottom=new VBox(8);bottom.getStyleClass().add("checkout-footer");bottom.setPadding(new Insets(12));message=new Label("Ready");message.getStyleClass().add("status-text");
        subtotal=new Label();gst=new Label();total=new Label();
        total.getStyleClass().add("checkout-total");
        VBox taxBreakdown=new VBox(4,subtotal,gst);
        taxBreakdown.setAlignment(Pos.CENTER_RIGHT);
        HBox sums=new HBox(28,taxBreakdown,total);
        sums.setAlignment(Pos.CENTER_RIGHT);
        Button cancel=new Button("Cancel sale");styleDanger(cancel);cancel.setOnAction(e->{if(confirm("Cancel sale?","Clear the active sale?")){service.cancel();message.setText("Sale cancelled");refresh();}focusScanner();});
        Button stash=new Button("Stash sale");stash.setOnAction(e->{try{service.stash();message.setText("Sale stashed");refresh();}catch(Exception ex){alert("Cannot stash",ex.getMessage());}finally{focusScanner();}});
        completionButton=new Button("Complete sale");completionButton.setOnAction(e->completeSale());stylePrimary(completionButton);
        Region actionSpacer=new Region();HBox.setHgrow(actionSpacer,Priority.ALWAYS);
        HBox actions=new HBox(10,actionSpacer,stash,cancel,completionButton);actions.setAlignment(Pos.CENTER_RIGHT);
        message.setWrapText(true);message.setMaxWidth(Double.MAX_VALUE);
        ScrollPane messageScroll=new ScrollPane(message);messageScroll.getStyleClass().add("checkout-message-scroll");
        messageScroll.setFitToWidth(true);messageScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        messageScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        messageScroll.setMinWidth(0);messageScroll.setMaxWidth(Double.MAX_VALUE);
        messageScroll.setMinHeight(36);messageScroll.setPrefHeight(36);messageScroll.setMaxHeight(72);
        message.textProperty().addListener((obs,oldText,newText)->{
            int rows=Arrays.stream(newText.split("\\R",-1)).mapToInt(line->Math.max(1,(line.length()+89)/90)).sum();
            messageScroll.setPrefHeight(Math.min(72,Math.max(36,rows*18+18)));
            messageScroll.setVvalue(0);
        });
        HBox statusRow=new HBox(16,messageScroll,sums);statusRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(messageScroll,Priority.ALWAYS);sums.setMinWidth(Region.USE_PREF_SIZE);
        bottom.getChildren().addAll(statusRow,actions);
        root.setBottom(bottom);tab.setContent(root);return tab;
    }
    private TableCell<SaleLine,SaleLine> quantityCell(){
        return new TableCell<>() {
            private final Button minus=new Button("−"),plus=new Button("+");
            private final TextField amount=new TextField();
            private final HBox controls=new HBox(4,minus,amount,plus);
            {amount.setPrefColumnCount(3);amount.setAlignment(Pos.CENTER);controls.setAlignment(Pos.CENTER_LEFT);
                minus.setAccessibleText("Decrease quantity");plus.setAccessibleText("Increase quantity");
                minus.setOnAction(e->adjust(-1));plus.setOnAction(e->adjust(1));
                amount.setOnAction(e->{commitAmount();focusScanner();});
                amount.focusedProperty().addListener((obs,wasFocused,isFocused)->{if(wasFocused&&!isFocused)commitAmount();});}
            private void adjust(int change){SaleLine line=getItem();if(line==null)return;
                int next=line.quantity()+change;
                if(next<1){message.setText("Use × to remove an item");focusScanner();return;}
                try{service.setQuantity(line.barcode(),Integer.toString(next));message.setText("Quantity updated");refresh();}
                catch(Exception ex){message.setText(ex.getMessage());}
                focusScanner();
            }
            private void commitAmount(){SaleLine line=getItem();if(line==null||amount.getText().equals(Integer.toString(line.quantity())))return;
                try{service.setQuantity(line.barcode(),amount.getText().trim());message.setText("Quantity updated");refresh();}
                catch(Exception ex){message.setText(ex.getMessage());amount.setText(Integer.toString(line.quantity()));}
            }
            @Override protected void updateItem(SaleLine line,boolean empty){super.updateItem(line,empty);
                if(empty||line==null){setGraphic(null);return;}
                amount.setText(Integer.toString(line.quantity()));minus.setDisable(line.quantity()==1);setGraphic(controls);
            }
        };
    }
    private Tab stashTab(){
        Tab tab=new Tab("Stashed sales");
        ListView<StashRecord> list=new ListView<>();
        List<StashRecord> allStashes=new ArrayList<>();
        Set<String> checkedStashes=new HashSet<>();
        TextArea details=detailsArea();
        Label checkedCount=new Label();
        TextField search=new TextField();
        search.setPromptText("Search stash number");
        Runnable updateChecked=()->checkedCount.setText(selectionCount(checkedStashes.size(),
                (int)list.getItems().stream().filter(s->checkedStashes.contains(s.id())).count(),"stashes"));
        Runnable filter=()->{
            String query=search.getText().trim().toLowerCase(Locale.ROOT);
            String selectedId=Optional.ofNullable(list.getSelectionModel().getSelectedItem()).map(StashRecord::id).orElse(null);
            list.getItems().setAll(allStashes.stream()
                    .filter(sale->sale.id().toLowerCase(Locale.ROOT).contains(query)).toList());
            StashRecord stillVisible=list.getItems().stream().filter(sale->sale.id().equals(selectedId)).findFirst().orElse(null);
            if(stillVisible==null)list.getSelectionModel().clearSelection();else list.getSelectionModel().select(stillVisible);
            updateChecked.run();
        };
        search.textProperty().addListener((obs,oldValue,newValue)->filter.run());
        Runnable reload=()->{checkedStashes.clear();allStashes.clear();allStashes.addAll(repository.listStashes());filter.run();};
        tab.setOnSelectionChanged(e->{if(tab.isSelected())reload.run();});
        list.getSelectionModel().selectedItemProperty().addListener((obs,oldSale,sale)->{
            details.setText(sale==null?"":ReceiptFormatter.stashPreview(sale,repository.getStashLines(sale.id())));
        });
        list.setCellFactory(view->new ListCell<>(){
            private final CheckBox checkbox=new CheckBox();
            private final Label summary=new Label();
            private final Button remove=new Button("×");
            private final HBox row=new HBox(8,checkbox,summary,remove);
            private StashRecord selectionBeforeCheck;
            private boolean pointerSelectionCaptured;
            {HBox.setHgrow(summary,Priority.ALWAYS);summary.setMaxWidth(Double.MAX_VALUE);
                checkbox.setAccessibleText("Select stash for deletion");
                checkbox.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED,e->{selectionBeforeCheck=list.getSelectionModel().getSelectedItem();pointerSelectionCaptured=true;});
                checkbox.setOnAction(e->{StashRecord sale=getItem();if(sale!=null){
                    if(checkbox.isSelected())checkedStashes.add(sale.id());else checkedStashes.remove(sale.id());
                    if(pointerSelectionCaptured){if(selectionBeforeCheck==null)list.getSelectionModel().clearSelection();else list.getSelectionModel().select(selectionBeforeCheck);pointerSelectionCaptured=false;}
                    updateChecked.run();
                }});
                remove.getStyleClass().add("icon-danger");remove.setAccessibleText("Delete stash");
                remove.setOnAction(e->{StashRecord sale=getItem();if(sale!=null)deleteStashes(List.of(sale.id()),reload);});}
            @Override protected void updateItem(StashRecord sale,boolean empty){super.updateItem(sale,empty);
                if(empty||sale==null){setGraphic(null);return;}
                checkbox.setSelected(checkedStashes.contains(sale.id()));
                summary.setText("Stash #"+sale.id().substring(0,8).toUpperCase(Locale.ROOT)+" · "+ReceiptFormatter.formatDateTime(sale.createdAt()));
                setGraphic(row);
            }
        });
        Label actionMessage=new Label();actionMessage.getStyleClass().add("status-text");actionMessage.setWrapText(true);
        Button resume=new Button("Resume selected");stylePrimary(resume);
        resume.setOnAction(e->{
            StashRecord selected=list.getSelectionModel().getSelectedItem();if(selected==null){actionMessage.setText("Select a visible stash to resume.");return;}
            String id=selected.id();
            try{repository.resumeStash(id);service=new SaleService(repository,catalog);refresh();message.setText("Stashed sale resumed");tabPane.getSelectionModel().select(checkoutTab);focusScanner();reload.run();}
            catch(Exception ex){actionMessage.setText(ex.getMessage());}
        });
        Button deleteSelected=new Button("Delete selected");styleDanger(deleteSelected);
        deleteSelected.setOnAction(e->{List<String> ids=allStashes.stream().map(StashRecord::id).filter(checkedStashes::contains).toList();deleteStashes(ids,reload,"Delete all "+ids.size()+" checked stashes, including any hidden by search?");});
        Button deleteAll=new Button("Delete all");styleDanger(deleteAll);
        deleteAll.setOnAction(e->{List<String> ids=allStashes.stream().map(StashRecord::id).toList();deleteStashes(ids,reload,"Delete every saved stash, regardless of search?");});
        Button refresh=new Button("Refresh");refresh.setOnAction(e->reload.run());
        checkedCount.getStyleClass().add("muted-text");VBox left=new VBox(10,actionBar(resume,deleteSelected,deleteAll,refresh),actionMessage,checkedCount,list);
        VBox.setVgrow(list,Priority.ALWAYS);
        BorderPane page=new BorderPane();page.getStyleClass().add("page");
        HBox searchBar=new HBox(8,new Label("Stash number"),search);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        searchBar.setPadding(new Insets(12,12,0,12));
        HBox.setHgrow(search,Priority.ALWAYS);
        Label pageHeading=sectionHeading("Stashed sales");pageHeading.getStyleClass().add("inset-heading");
        page.setTop(new VBox(2,pageHeading,searchBar));
        page.setCenter(splitPage(left,previewPane("Stash preview",details)));
        tab.setContent(page);return tab;
    }
    private void deleteStashes(List<String> ids,Runnable reload){deleteStashes(ids,reload,ids.size()==1?"Delete this stashed sale?":"Delete all "+ids.size()+" checked stashes, including those hidden by search?");}
    private void deleteStashes(List<String> ids,Runnable reload,String prompt){
        if(ids.isEmpty())return;
        if(!confirm("Delete stashed sales?",prompt))return;
        try{repository.deleteStashes(ids);reload.run();}catch(Exception ex){alert("Cannot delete stashed sales",ex.getMessage());}
    }
    private Tab historyTab(){
        Tab tab=new Tab("History");
        ListView<CompletedSale> list=new ListView<>();
        List<CompletedSale> allSales=new ArrayList<>();
        Set<String> checkedSales=new HashSet<>();
        TextArea details=detailsArea();
        ImageView paynowImage=new ImageView();paynowImage.setPreserveRatio(true);
        Label qrStatus=new Label();qrStatus.setWrapText(true);qrStatus.getStyleClass().add("muted-text");qrStatus.setManaged(false);clearQr(paynowImage);
        VBox receiptContent=new VBox(8,details,paynowImage,qrStatus);
        VBox.setVgrow(details,Priority.ALWAYS);
        Label checkedCount=new Label();
        TextField search=new TextField();search.setPromptText("Search receipt number");
        DatePicker from=new DatePicker(),to=new DatePicker();
        Label filterError=new Label();filterError.getStyleClass().add("error-text");
        Runnable updateChecked=()->checkedCount.setText(selectionCount(checkedSales.size(),
                (int)list.getItems().stream().filter(s->checkedSales.contains(s.id())).count(),"receipts"));
        Runnable filter=()->{
            String selectedId=Optional.ofNullable(list.getSelectionModel().getSelectedItem()).map(CompletedSale::id).orElse(null);
            try{
                list.getItems().setAll(HistoryFilter.apply(allSales,search.getText(),from.getValue(),to.getValue()));
                filterError.setText("");
            }catch(IllegalArgumentException ex){list.getItems().clear();filterError.setText(ex.getMessage());}
            CompletedSale stillVisible=list.getItems().stream().filter(sale->sale.id().equals(selectedId)).findFirst().orElse(null);
            if(stillVisible==null)list.getSelectionModel().clearSelection();else list.getSelectionModel().select(stillVisible);
            updateChecked.run();
        };
        search.textProperty().addListener((obs,oldValue,newValue)->filter.run());
        from.valueProperty().addListener((obs,oldValue,newValue)->filter.run());
        to.valueProperty().addListener((obs,oldValue,newValue)->filter.run());
        Runnable reload=()->{checkedSales.clear();allSales.clear();allSales.addAll(repository.listSales());filter.run();};
        list.setCellFactory(view->new ListCell<>(){
            private final CheckBox checkbox=new CheckBox();
            private final Label summary=new Label();
            private final Button remove=new Button("×");
            private final HBox row=new HBox(8,checkbox,summary,remove);
            private CompletedSale selectionBeforeCheck;
            private boolean pointerSelectionCaptured;
            {HBox.setHgrow(summary,Priority.ALWAYS);summary.setMaxWidth(Double.MAX_VALUE);
                checkbox.setAccessibleText("Select receipt for deletion");
                checkbox.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED,e->{selectionBeforeCheck=list.getSelectionModel().getSelectedItem();pointerSelectionCaptured=true;});
                checkbox.setOnAction(e->{CompletedSale sale=getItem();if(sale!=null){
                    if(checkbox.isSelected())checkedSales.add(sale.id());else checkedSales.remove(sale.id());
                    if(pointerSelectionCaptured){if(selectionBeforeCheck==null)list.getSelectionModel().clearSelection();else list.getSelectionModel().select(selectionBeforeCheck);pointerSelectionCaptured=false;}
                    updateChecked.run();
                }});
                remove.getStyleClass().add("icon-danger");remove.setAccessibleText("Delete completed sale");
                remove.setOnAction(e->{CompletedSale sale=getItem();if(sale!=null)deleteSales(List.of(sale.id()),reload);});}
            @Override protected void updateItem(CompletedSale sale,boolean empty){super.updateItem(sale,empty);
                if(empty||sale==null){setGraphic(null);return;}
                checkbox.setSelected(checkedSales.contains(sale.id()));
                summary.setText(sale.receiptNumber()+" · "+ReceiptFormatter.formatDateTime(sale.completedAt()));
                setGraphic(row);
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((obs,oldSale,sale)->{
            String receiptText=sale==null?"":receipt(sale);
            details.setText(receiptText);
            details.setPrefRowCount(Math.max(1,receiptText.split("\\R").length));
            clearQr(paynowImage);qrStatus.setText("");qrStatus.setManaged(false);
            if(sale!=null){double textLeftInset=previewTextLeftInset(details);
                showQr(sale,paynowImage,qrStatus,receiptTextWidth(details.getFont()),textLeftInset);}
            boolean hasQr=paynowImage.isManaged()&&paynowImage.getImage()!=null;
            if(hasQr){
                VBox.setVgrow(details,Priority.NEVER);
                details.applyCss();
                double contentHeight=details.prefHeight(-1);
                details.setMinHeight(contentHeight);details.setPrefHeight(contentHeight);details.setMaxHeight(contentHeight);
            }else{
                VBox.setVgrow(details,Priority.ALWAYS);
                details.setMinHeight(Region.USE_COMPUTED_SIZE);details.setPrefHeight(Region.USE_COMPUTED_SIZE);details.setMaxHeight(Double.MAX_VALUE);
            }
        });
        tab.setOnSelectionChanged(e->{if(tab.isSelected())reload.run();});
        Button refresh=new Button("Refresh");refresh.setOnAction(e->reload.run());
        Label actionMessage=new Label();actionMessage.getStyleClass().add("status-text");actionMessage.setWrapText(true);
        Button print=new Button("Print receipt");stylePrimary(print);
        print.setOnAction(e->{CompletedSale selected=list.getSelectionModel().getSelectedItem();
            if(selected==null){actionMessage.setText("Select a visible receipt to print.");return;}
            actionMessage.setText("");printReceipt(selected);});
        Button deleteSelected=new Button("Delete selected");styleDanger(deleteSelected);
        deleteSelected.setOnAction(e->{List<String> ids=allSales.stream().map(CompletedSale::id).filter(checkedSales::contains).toList();deleteSales(ids,reload,"Delete all "+ids.size()+" checked sales, including any hidden by filters? This will change statistics.");});
        Button deleteAll=new Button("Delete all");styleDanger(deleteAll);
        deleteAll.setOnAction(e->deleteSales(allSales.stream().map(CompletedSale::id).toList(),reload,"Delete every completed sale, regardless of filters? This will change statistics."));
        checkedCount.getStyleClass().add("muted-text");VBox left=new VBox(10,actionBar(print,deleteSelected,deleteAll,refresh),actionMessage,checkedCount,list);VBox.setVgrow(list,Priority.ALWAYS);
        BorderPane page=new BorderPane();page.getStyleClass().add("page");
        Button clearDates=new Button("Clear dates");
        clearDates.setOnAction(e->{from.setValue(null);to.setValue(null);});
        FlowPane filters=actionBar(new Label("Receipt number"),search,new Label("From"),from,new Label("To"),to,clearDates);
        filters.setPadding(new Insets(12,12,0,12));
        Label pageHeading=sectionHeading("History");pageHeading.getStyleClass().add("inset-heading");
        ScrollPane receiptScroll=new ScrollPane(receiptContent);
        receiptScroll.setFitToWidth(true);
        receiptScroll.setFitToHeight(true);
        receiptScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        receiptScroll.setMinHeight(0);
        VBox receiptPane=new VBox(8,sectionHeading("Receipt preview"),receiptScroll);
        receiptPane.getStyleClass().add("preview-pane");
        receiptPane.setMinHeight(0);
        receiptPane.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(receiptScroll,Priority.ALWAYS);
        page.setTop(new VBox(4,pageHeading,filters,filterError));page.setCenter(splitPage(left,receiptPane));
        tab.setContent(page);return tab;
    }
    private void deleteSales(List<String> ids,Runnable reload){
        deleteSales(ids,reload,ids.size()==1?"Delete this completed sale? This will change statistics.":"Delete all "+ids.size()+" checked sales, including those hidden by filters? This will change statistics.");
    }
    private void deleteSales(List<String> ids,Runnable reload,String prompt){
        if(ids.isEmpty())return;
        if(!confirm("Delete completed sales?",prompt))return;
        try{repository.deleteSales(ids);reload.run();}catch(Exception ex){alert("Cannot delete completed sales",ex.getMessage());}
    }
    private TextArea detailsArea(){TextArea area=new TextArea();area.setEditable(false);area.setWrapText(false);area.getStyleClass().add("receipt-preview");area.setPromptText("Select a transaction to view its details");return area;}
    private SplitPane splitPage(Node left,Node right){SplitPane pane=new SplitPane(left,right);pane.setDividerPositions(0.5);pane.setPadding(new Insets(12));return pane;}
    private Tab statsTab(){
        Tab tab=new Tab("Summary");
        VBox box=new VBox(12);box.getStyleClass().add("page");box.setPadding(new Insets(16));
        DatePicker from=new DatePicker(),to=new DatePicker();
        Label status=new Label();
        status.getStyleClass().add("error-text");
        Label period=new Label();
        Label transactionMetric=new Label(),revenueMetric=new Label(),gstMetric=new Label(),collectedMetric=new Label();
        TableView<ItemRanking> items=new TableView<>();
        items.setPlaceholder(new Label("No completed sales match this period."));
        TableColumn<ItemRanking,String> name=new TableColumn<>("Product name");
        name.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(v.getValue().name()));
        name.setPrefWidth(360);
        TableColumn<ItemRanking,Integer> quantity=new TableColumn<>("Quantity");
        quantity.setCellValueFactory(v->new javafx.beans.property.SimpleObjectProperty<>(v.getValue().quantity()));
        quantity.setPrefWidth(140);
        TableColumn<ItemRanking,BigDecimal> revenue=new TableColumn<>("Revenue before GST");
        revenue.setCellValueFactory(v->new javafx.beans.property.SimpleObjectProperty<>(v.getValue().revenue()));
        revenue.setCellFactory(v->new TableCell<>(){
            {setAlignment(Pos.CENTER_RIGHT);}
            @Override protected void updateItem(BigDecimal value,boolean empty){super.updateItem(value,empty);setText(empty||value==null?null:money(value));}
        });
        revenue.setPrefWidth(190);
        items.getColumns().addAll(name,quantity,revenue);
        items.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        items.getSortOrder().add(revenue);revenue.setSortType(TableColumn.SortType.DESCENDING);
        Runnable reload=()->{
            try{
                SalesSummary summary=statistics.summary(from.getValue(),to.getValue());
                StatsSnapshot amount=summary.totals();
                transactionMetric.setText(Integer.toString(amount.transactionCount()));
                revenueMetric.setText(money(amount.subtotal()));gstMetric.setText(money(amount.gst()));collectedMetric.setText(money(amount.total()));
                period.setText(summaryPeriod(summary.from(),summary.to()));
                status.setText("");
                items.getItems().setAll(summary.items());items.sort();
            }catch(IllegalArgumentException ex){
                items.getItems().clear();
                transactionMetric.setText("—");revenueMetric.setText("—");gstMetric.setText("—");collectedMetric.setText("—");
                period.setText("Invalid date range");status.setText(ex.getMessage());
            }
        };
        from.valueProperty().addListener((obs,oldValue,newValue)->reload.run());
        to.valueProperty().addListener((obs,oldValue,newValue)->reload.run());
        Button today=new Button("Today");today.setOnAction(e->{LocalDate date=LocalDate.now();from.setValue(date);to.setValue(date);});
        Button all=new Button("All transactions");all.setOnAction(e->{from.setValue(null);to.setValue(null);});
        Button refresh=new Button("Refresh");refresh.setOnAction(e->reload.run());
        Button print=new Button("Print sales summary");print.setOnAction(e->{
            try{
                SalesSummary summary=statistics.summary(from.getValue(),to.getValue());
                String printPeriod=summary.from()==null&&summary.to()==null?"all transactions"
                        :"from "+summaryPeriodDate(summary.from())+" to "+summaryPeriodDate(summary.to());
                if(confirm("Print sales summary?","Print the sales summary for "+printPeriod+"?"))
                    printText(ReceiptFormatter.summary(summary));
            }catch(IllegalArgumentException ex){error("Invalid date range",ex.getMessage());}
        });
        Button export=new Button("Export sales report");stylePrimary(export);export.setOnAction(e->{
            try{
                SalesSummary summary=statistics.summary(from.getValue(),to.getValue());
                FileChooser chooser=new FileChooser();chooser.setTitle("Save sales report");
                FileChooser.ExtensionFilter xlsxFilter=new FileChooser.ExtensionFilter("Excel workbook (*.xlsx)","*.xlsx");
                FileChooser.ExtensionFilter csvFilter=new FileChooser.ExtensionFilter("CSV exact-value interchange (*.csv)","*.csv");
                chooser.getExtensionFilters().setAll(xlsxFilter,csvFilter);
                chooser.setSelectedExtensionFilter(xlsxFilter);
                chooser.setInitialFileName(SalesReportXlsx.suggestedFileName(summary.from(),summary.to()));
                java.io.File file=chooser.showSaveDialog(stage);
                if(file==null)return;
                boolean asXlsx=chooser.getSelectedExtensionFilter()==xlsxFilter;
                Path destination=reportDestination(file.toPath(),asXlsx?".xlsx":".csv");
                List<CompletedSale> sales=repository.listSales();
                if(asXlsx)SalesReportXlsx.write(destination,summary,sales);
                else Files.writeString(destination,SalesReportCsv.format(summary,sales),StandardCharsets.UTF_8);
                alert("Sales report saved",destination.toString());
            }catch(IllegalArgumentException ex){error("Invalid date range",ex.getMessage());}
            catch(IOException|SecurityException ex){error("Could not save sales report",ex.getMessage());}
        });
        HBox reportActions=new HBox(8,print,export);
        period.getStyleClass().add("period-text");FlowPane dates=actionBar(new Label("From"),from,new Label("To"),to,today,all,refresh,reportActions,period);
        FlowPane metrics=actionBar(metricCard("Transactions",transactionMetric),metricCard("Revenue before GST",revenueMetric),
                metricCard("GST collected",gstMetric),metricCard("Amount collected",collectedMetric));
        status.setWrapText(true);
        box.getChildren().addAll(sectionHeading("Sales summary"),dates,status,metrics,sectionHeading("Item sales summary"),items);
        VBox.setVgrow(items,Priority.ALWAYS);
        tab.setContent(box);tab.setOnSelectionChanged(e->{if(tab.isSelected())reload.run();});reload.run();return tab;
    }
    private static Path reportDestination(Path path,String extension){
        String name=path.getFileName().toString();String lower=name.toLowerCase(Locale.ROOT);
        if(lower.endsWith(".csv")||lower.endsWith(".xlsx"))name=name.substring(0,name.lastIndexOf('.'))+extension;
        else name+=extension;
        return path.resolveSibling(name);
    }
    private static String summaryPeriodDate(LocalDate date){return date==null?"all dates":date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));}
    private static String summaryPeriod(LocalDate from,LocalDate to){
        if(LocalDate.now().equals(from)&&LocalDate.now().equals(to))return "Period: Today ("+summaryPeriodDate(from)+")";
        if(from==null&&to==null)return "Period: all transactions";
        if(from==null)return "Period: through "+summaryPeriodDate(to);
        if(to==null)return "Period: from "+summaryPeriodDate(from);
        return "Period: "+summaryPeriodDate(from)+" to "+summaryPeriodDate(to);
    }
    private static String selectionCount(int selected,int visible,String noun){
        int hidden=selected-visible;
        return selected+" "+noun+" checked for deletion"+(hidden>0?" ("+hidden+" hidden by filters)":"");
    }
    private static Label sectionHeading(String title){Label label=new Label(title);
        label.getStyleClass().add("section-heading");return label;}
    private static void stylePrimary(Button button){button.getStyleClass().add("primary-button");}
    private static void styleDanger(Button button){button.getStyleClass().add("danger-button");}
    private static FlowPane actionBar(Node... controls){FlowPane bar=new FlowPane(8,8,controls);bar.setAlignment(Pos.CENTER_LEFT);return bar;}
    private static VBox previewPane(String title,TextArea details){VBox pane=new VBox(8,sectionHeading(title),details);pane.getStyleClass().add("preview-pane");
        VBox.setVgrow(details,Priority.ALWAYS);return pane;}
    private static VBox metricCard(String title,Label value){Label heading=new Label(title);
        heading.getStyleClass().add("metric-label");value.getStyleClass().add("metric-value");
        VBox card=new VBox(4,heading,value);card.setMinWidth(175);
        card.getStyleClass().add("metric-card");return card;}
    private void chooseCatalog(){FileChooser fc=new FileChooser();fc.setTitle("Select product workbook");fc.getExtensionFilters().setAll(new FileChooser.ExtensionFilter("Excel workbooks (*.xlsx)","*.xlsx"));java.io.File f=fc.showOpenDialog(stage);if(f==null)return;try{if(!f.getName().toLowerCase(Locale.ROOT).endsWith(".xlsx")){alert("Unsupported catalog file","Select an Excel workbook (.xlsx).");return;}CatalogLoadResult result=new XlsxCatalogLoader().load(f.toPath());if(!result.usable()){alert("No usable products",String.join("\n",result.diagnostics()));return;}catalog=result.products();source=f.toPath();service=new SaleService(repository,catalog);scan.setDisable(false);catalogStatus.setText("Loaded "+source.getFileName()+" · "+catalog.size()+" products");catalogStatus.setTooltip(new Tooltip(source.toString()));String d=result.diagnostics().isEmpty()?"No row issues":String.join("\n",result.diagnostics());message.setText("Catalog loaded. "+d);refresh();focusScanner();}catch(IOException ex){alert("Could not load workbook",ex.getMessage());}}
    private Tab settingsTab(){
        Tab tab=new Tab("Settings");
        VBox page=new VBox(12);page.getStyleClass().add("page");page.setPadding(new Insets(16));
        Label heading=sectionHeading("Settings"),methodsHeading=sectionHeading("Payment methods");
        Label guidance=new Label("Choose which payment methods are available when completing a sale.");
        ListView<String> methods=new ListView<>();methods.setPrefHeight(220);
        TextField name=new TextField();name.setPromptText("New payment method");name.setPrefWidth(260);
        Button add=new Button("Add");
        Runnable reload=()->methods.getItems().setAll(repository.listPaymentMethods());
        add.setOnAction(e->{try{repository.addPaymentMethod(name.getText());name.clear();reload.run();}catch(Exception ex){error("Cannot add payment method",ex.getMessage());}});
        name.setOnAction(e->add.fire());
        Button remove=new Button("Remove selected");styleDanger(remove);
        remove.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                ()->methods.getSelectionModel().getSelectedItem()==null||methods.getItems().size()<=1,
                methods.getSelectionModel().selectedItemProperty(),methods.getItems()));
        Label removeHint=new Label("Select a payment method to remove it.");removeHint.getStyleClass().add("muted-text");
        Runnable updateRemoveHint=()->{String selected=methods.getSelectionModel().getSelectedItem();
            removeHint.setText(methods.getItems().size()<=1?"At least one payment method must remain."
                    :selected==null?"Select a payment method to remove it.":"Selected: "+selected);};
        methods.getSelectionModel().selectedItemProperty().addListener((obs,oldValue,selected)->updateRemoveHint.run());
        methods.getItems().addListener((javafx.collections.ListChangeListener<String>)change->updateRemoveHint.run());
        remove.setOnAction(e->{String selected=methods.getSelectionModel().getSelectedItem();if(selected==null)return;
            if(!confirm("Remove payment method?","Remove "+selected+" from available payment methods?"))return;
            try{repository.deletePaymentMethod(selected);reload.run();}catch(Exception ex){error("Cannot remove payment method",ex.getMessage());}});
        TextField companyName=new TextField(repository.getSetting("company_name"));
        companyName.setPromptText("Company name on receipt");companyName.setMaxWidth(420);
        Label companySaved=new Label();companySaved.getStyleClass().add("status-text");
        Button saveCompany=new Button("Save company name");stylePrimary(saveCompany);
        saveCompany.setOnAction(e->{try{repository.saveSetting("company_name",companyName.getText());companyName.setText(repository.getSetting("company_name"));companySaved.setText("Company name saved.");}
            catch(Exception ex){error("Cannot save company name",ex.getMessage());}});
        TextField gstRegistration=new TextField(repository.getSetting("gst_registration_number"));
        gstRegistration.setPromptText("GST registration number on receipt");gstRegistration.setMaxWidth(420);
        Label gstSaved=new Label();gstSaved.getStyleClass().add("status-text");
        Button saveGst=new Button("Save GST registration number");stylePrimary(saveGst);
        saveGst.setOnAction(e->{try{repository.saveSetting("gst_registration_number",gstRegistration.getText());gstRegistration.setText(repository.getSetting("gst_registration_number"));gstSaved.setText("GST registration number saved.");}
            catch(Exception ex){error("Cannot save GST registration number",ex.getMessage());}});
        companyName.textProperty().addListener((obs,oldValue,newValue)->companySaved.setText(""));
        gstRegistration.textProperty().addListener((obs,oldValue,newValue)->gstSaved.setText(""));
        Label paynowHeading=sectionHeading("PayNow UEN");
        Label paynowGuidance=new Label("Enter the business Singapore UEN registered for PayNow with your bank or payment provider. This offline app cannot verify registration. Leave blank and save to disable QR codes for future sales.");paynowGuidance.setWrapText(true);paynowGuidance.getStyleClass().add("muted-text");
        TextField paynowUen=new TextField(repository.getSetting("paynow_uen"));paynowUen.setPromptText("Singapore UEN");paynowUen.setMaxWidth(420);
        Label paynowSaved=new Label();paynowSaved.getStyleClass().add("status-text");
        Button savePaynow=new Button("Save PayNow UEN");stylePrimary(savePaynow);
        savePaynow.setOnAction(e->{try{repository.saveSetting("paynow_uen",paynowUen.getText());paynowUen.setText(repository.getSetting("paynow_uen"));paynowSaved.setText(paynowUen.getText().isBlank()?"PayNow QR disabled for future sales.":"PayNow UEN saved.");}
            catch(Exception ex){paynowSaved.setText(ex.getMessage());paynowSaved.getStyleClass().remove("status-text");if(!paynowSaved.getStyleClass().contains("error-text"))paynowSaved.getStyleClass().add("error-text");}});
        paynowUen.textProperty().addListener((obs,oldValue,newValue)->{paynowSaved.setText("");paynowSaved.getStyleClass().remove("error-text");if(!paynowSaved.getStyleClass().contains("status-text"))paynowSaved.getStyleClass().add("status-text");});
        page.getChildren().addAll(heading,sectionHeading("Company name"),companyName,saveCompany,companySaved,
                sectionHeading("GST registration number"),gstRegistration,saveGst,gstSaved,
                paynowHeading,paynowGuidance,paynowUen,savePaynow,paynowSaved,
                methodsHeading,guidance,actionBar(name,add),methods,removeHint,remove);
        ScrollPane settingsScroll=new ScrollPane(page);settingsScroll.setFitToWidth(true);
        settingsScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        tab.setContent(settingsScroll);tab.setOnSelectionChanged(e->{if(tab.isSelected()){
            reload.run();companyName.setText(repository.getSetting("company_name"));gstRegistration.setText(repository.getSetting("gst_registration_number"));paynowUen.setText(repository.getSetting("paynow_uen"));
        }});reload.run();return tab;
    }
    private Optional<String> selectPaymentMethod(){
        List<String> available=repository.listPaymentMethods();
        if(available.isEmpty()){error("No payment methods","Add a payment method in Settings before completing a sale.");return Optional.empty();}
        ToggleGroup choice=new ToggleGroup();VBox options=new VBox(8);
        for(String method:available){RadioButton radio=new RadioButton(method);radio.setUserData(method);radio.setToggleGroup(choice);
            radio.setWrapText(true);radio.setMaxWidth(Double.MAX_VALUE);options.getChildren().add(radio);}
        ScrollPane choices=new ScrollPane(options);choices.setFitToWidth(true);choices.setPrefViewportHeight(Math.min(240,available.size()*35));
        choices.setMaxHeight(260);choices.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        Alert prompt=new Alert(Alert.AlertType.CONFIRMATION);prompt.setTitle("Payment method");prompt.setHeaderText("Select the payment method used");
        styleDialog(prompt);
        prompt.getButtonTypes().setAll(ButtonType.OK,ButtonType.CANCEL);
        prompt.getDialogPane().setContent(choices);
        Button proceed=(Button)prompt.getDialogPane().lookupButton(ButtonType.OK);
        proceed.disableProperty().bind(choice.selectedToggleProperty().isNull());
        return prompt.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK
                ?Optional.of((String)choice.getSelectedToggle().getUserData()):Optional.empty();
    }
    private String receipt(CompletedSale sale){return ReceiptFormatter.receipt(sale,
            repository.getSetting("company_name"),repository.getSetting("gst_registration_number"));}
    private static void clearQr(ImageView view){view.setImage(null);view.setFitWidth(0);view.setFitHeight(0);view.setTranslateX(0);view.setManaged(false);}
    private void showQr(CompletedSale sale,ImageView view,Label status,double targetWidth,double textLeftInset){
        clearQr(view);
        if(!PayNowQr.isPayNowSale(sale)){status.setText("");status.setManaged(false);return;}
        try{Optional<String> payload=PayNowQr.payload(sale);if(payload.isPresent()){double side=qrSideForTextWidth(targetWidth);view.setImage(PayNowQr.image(payload.get(),Math.max(320,(int)Math.ceil(side))));view.setFitWidth(side);view.setFitHeight(side);view.setPreserveRatio(true);view.setTranslateX(textLeftInset);view.setManaged(true);status.setText("Scan to pay via PayNow. Review the recipient and amount in your banking app; payment is not verified here.");status.setManaged(true);}
            else {status.setText(sale.paynowUen()==null||sale.paynowUen().isBlank()?"PayNow QR unavailable: no UEN was configured when this sale completed.":"No PayNow payment due for this zero-total sale.");status.setManaged(true);}}
        catch(Exception ex){status.setText("PayNow QR unavailable: "+ex.getMessage());status.setManaged(true);}
    }
    private void printReceipt(CompletedSale sale){
        try{
            PrinterJob job=PrinterJob.createPrinterJob();if(job==null){alert("Printing unavailable","No local printer is available.");return;}
            if(!job.showPrintDialog(stage)){alert("Print cancelled","The sale data is unchanged.");return;}
            PageLayout layout=job.getJobSettings().getPageLayout();Font font=Font.font("Monospaced",9);double qrWidth=receiptTextWidth(font);
            Optional<String> payload=Optional.empty();WritableImage qr=null;String qrFailure=null;
            try{payload=PayNowQr.payload(sale);if(payload.isPresent())qr=PayNowQr.image(payload.get(),480);}
            catch(Exception ex){qrFailure=ex.getMessage();}
            if(qr!=null){try{printedQrSide(layout.getPrintableWidth(),layout.getPrintableHeight(),qrWidth);}
                catch(IllegalArgumentException ex){job.cancelJob();alert("PayNow QR unavailable","The selected printer page cannot fit a scannable QR code at the 32-character receipt text width. The sale remains saved; retry from History with a larger paper size.");return;}}
            String textContent=receipt(sale);
            if(PayNowQr.isPayNowSale(sale)){
                if(payload.isEmpty()&&qrFailure==null)textContent+=sale.paynowUen()==null||sale.paynowUen().isBlank()?"PayNow QR unavailable: no UEN was configured.\n":"No PayNow payment is due.\n";
                if(qrFailure!=null)textContent+="PayNow QR unavailable: "+qrFailure+"\n";
            }
            List<Group> pages;
            try{pages=composeReceiptPages(textContent,font,layout.getPrintableWidth(),layout.getPrintableHeight(),qr);}
            catch(IllegalArgumentException ex){job.cancelJob();alert("PayNow QR unavailable","The selected printer page cannot fit a scannable QR code at the 32-character receipt text width. The sale remains saved; retry from History with a larger paper size.");return;}
            for(Group page:pages)if(!job.printPage(layout,page)){job.cancelJob();alert("Print failed","The printer rejected the receipt. The saved sale is unchanged.");return;}
            if(!job.endJob()){job.cancelJob();alert("Print failed","The printer could not finish the receipt. The saved sale is unchanged.");return;}
            if(qrFailure!=null)alert("PayNow QR unavailable","The receipt was printed without a valid QR: "+qrFailure+". Retry from History.");else alert("Printing","Sent to printer queue.");
        }catch(Exception ex){alert("Print failed",ex.getMessage());}
    }
    static double printedQrSide(double printableWidth,double printableHeight){
        double side=Math.min(printableWidth-16,printableHeight-16);
        if(!Double.isFinite(side)||side<120)throw new IllegalArgumentException("Printable page is too small for a scannable PayNow QR code.");
        return side;
    }
    static double receiptTextWidth(Font font){return measuredWidth("M".repeat(32),font);}
    private static double previewTextLeftInset(TextArea area){
        area.applyCss();area.layout();
        Node text=area.lookup(".text");
        if(text==null||area.getScene()==null)return 8;
        return Math.max(0,text.localToScene(0,0).getX()-area.localToScene(0,0).getX());
    }
    static double qrSideForTextWidth(double textWidth){
        if(!Double.isFinite(textWidth)||textWidth<120)throw new IllegalArgumentException("The 32-character receipt width is too small for a scannable PayNow QR code.");
        return textWidth;
    }
    static double printedQrSide(double printableWidth,double printableHeight,double targetWidth){
        double side=qrSideForTextWidth(targetWidth);
        if(!Double.isFinite(printableWidth)||!Double.isFinite(printableHeight)||printableWidth<side+8||printableHeight<side)
            throw new IllegalArgumentException("The selected printer page cannot fit a scannable PayNow QR code at the receipt text width.");
        return side;
    }
    static List<Group> composeReceiptPages(String content,Font font,double printableWidth,double printableHeight,WritableImage qr){
        double qrWidth=receiptTextWidth(font);
        if(qr!=null)printedQrSide(printableWidth,printableHeight,qrWidth);
        List<String> lines=wrapAtWidth(content,font,Math.max(1,printableWidth-8));
        if(lines.size()>1&&lines.getLast().isEmpty())lines.removeLast();
        Text lineMetric=new Text("Ag");lineMetric.setFont(font);
        double lineHeight=lineMetric.getLayoutBounds().getHeight()+2;
        int linesPerPage=Math.max(1,(int)((printableHeight-lineHeight-8)/lineHeight));
        List<Group> pages=new ArrayList<>();
        for(int start=0;start<lines.size();start+=linesPerPage){
            int end=Math.min(lines.size(),start+linesPerPage);
            Text text=new Text(String.join("\n",lines.subList(start,end)));text.setFont(font);text.setX(8);text.setY(font.getSize());
            Group page=new Group(text);pages.add(page);
            if(qr!=null&&end==lines.size()){
                Text renderedText=new Text(String.join("\n",lines.subList(start,end)));renderedText.setFont(font);renderedText.setX(8);renderedText.setY(font.getSize());
                double qrY=renderedText.getBoundsInParent().getMaxY()+8;
                try{double side=qrSideForTextWidth(qrWidth);
                    if(qrWidth>printableWidth-8||qrY+side>printableHeight)throw new IllegalArgumentException("Insufficient space below receipt text.");
                    ImageView qrView=new ImageView(qr);qrView.setFitWidth(side);qrView.setFitHeight(side);qrView.setPreserveRatio(true);qrView.setX(8);qrView.setY(qrY);page.getChildren().add(qrView);
                }catch(IllegalArgumentException ignored){/* Place the QR on the immediately following page. */}
            }
        }
        if(qr!=null&&pages.stream().noneMatch(page->page.getChildren().size()>1)){
            double side=printedQrSide(printableWidth,printableHeight,qrWidth);
            ImageView qrView=new ImageView(qr);qrView.setFitWidth(side);qrView.setFitHeight(side);qrView.setPreserveRatio(true);qrView.setX(8);qrView.setY((printableHeight-side)/2);
            pages.add(new Group(qrView));
        }
        return pages;
    }
    private void completeSale(){try{if(catalog.isEmpty()){message.setText("Load a usable product workbook before completing a sale.");return;}if(service.lines().isEmpty()){alert("Empty sale","Scan at least one item before completing.");return;}Optional<String> payment=selectPaymentMethod();if(payment.isEmpty())return;if(!confirm("Complete sale?","Payment method: "+payment.get()+"\n\nClose this transaction?"))return;try{CompletedSale sale=service.complete(payment.get());message.setText("Sale saved. "+sale.receiptNumber());refresh();if(confirm("Sale completed","Print receipt now?"))printReceipt(sale);}catch(Exception ex){alert("Sale was not completed",ex.getMessage());}}finally{focusScanner();}}
    private void printText(String content){try{PrinterJob job=PrinterJob.createPrinterJob();if(job==null){alert("Printing unavailable","No local printer is available.");return;}if(!job.showPrintDialog(stage)){alert("Print cancelled","The sale data is unchanged.");return;}PageLayout layout=job.getJobSettings().getPageLayout();Font font=Font.font("Monospaced",9);List<String> lines=wrapAtWidth(content,font,Math.max(1,layout.getPrintableWidth()-16));double lineHeight=new Text("Ag").getLayoutBounds().getHeight()+2;int linesPerPage=Math.max(1,(int)((layout.getPrintableHeight()-lineHeight)/lineHeight));for(int start=0;start<lines.size();start+=linesPerPage){int end=Math.min(lines.size(),start+linesPerPage);Text node=new Text(String.join("\n",lines.subList(start,end)));node.setFont(font);node.setX(8);node.setY(font.getSize());if(!job.printPage(layout,new Group(node))){job.cancelJob();alert("Print failed","The printer rejected a page. The saved data is unchanged.");return;}}if(!job.endJob()){job.cancelJob();alert("Print failed","The printer could not finish the job. The saved data is unchanged.");return;}alert("Printing", "Sent to printer queue.");}catch(Exception e){alert("Print failed",e.getMessage());}}
    private static List<String> wrapAtWidth(String text,Font font,double maxWidth){List<String> wrapped=new ArrayList<>();for(String paragraph:text.split("\\R",-1)){if(paragraph.isEmpty()){wrapped.add("");continue;}String line="";for(int i=0;i<paragraph.length();i++){String next=line+paragraph.charAt(i);if(!line.isEmpty()&&measuredWidth(next,font)>maxWidth){wrapped.add(line);line="";}line+=paragraph.charAt(i);}wrapped.add(line);}return wrapped;}
    private static double measuredWidth(String value,Font font){Text text=new Text(value);text.setFont(font);return text.getLayoutBounds().getWidth();}
    private void updateScanCue(){if(scan==null)return;boolean suffixMode=lastSixMode!=null&&lastSixMode.isSelected();scanLabel.setText(suffixMode?"Last 6 barcode characters":"Barcode");scan.setPromptText(suffixMode?"Enter exactly 6 characters and press Enter":"Scan barcode and press Enter");lastSixMode.setAccessibleText(suffixMode?"Last-six-character barcode entry mode selected; activate to use full barcode mode":"Full barcode entry mode selected; activate to use last-six-character mode");}
    private void submitScan(){String code=scan.getText();boolean retryAfterFailure=false;
        try{
            if(catalog.isEmpty()){message.setText("Load a usable product workbook before scanning.");}
            else if(lastSixMode.isSelected()){
                SaleService.LastSixScanResult result=service.scanLastSix(code);
                message.setText(switch(result){case ADDED->"Added product matching last six characters: "+code;case INVALID->"Enter exactly six barcode characters.";case NOT_FOUND->"No product found with barcode ending in "+code+".";case AMBIGUOUS->"More than one product has a barcode ending in "+code+". Enter the full barcode instead.";});
            }else{boolean ok=service.scan(code);message.setText(ok?"Added "+code:"No matching product for barcode: "+code);}
        }catch(RuntimeException ex){
            message.setText("Could not save this item to the active sale. Check the sale before retrying."+(ex.getMessage()==null||ex.getMessage().isBlank()?"":" "+ex.getMessage()));
            retryAfterFailure=true;
        }finally{
            if(retryAfterFailure)scan.setText(code);else scan.clear();
            focusScanner(retryAfterFailure);
            refresh();
        }
    }
    private void focusScanner(){focusScanner(false);}
    private void focusScanner(boolean selectAll){if(scan!=null&&!scan.isDisabled())Platform.runLater(()->{scan.requestFocus();if(selectAll)scan.selectAll();});}
    private void refresh(){if(table!=null)table.getItems().setAll(service.lines());if(subtotal!=null){SaleTotals t=service.totals();subtotal.setText("Subtotal: "+money(t.subtotal()));gst.setText("GST (9%): "+money(t.gst()));total.setText("PAYABLE: "+money(t.total()));}if(scan!=null)scan.setDisable(catalog.isEmpty());if(completionButton!=null)completionButton.setDisable(catalog.isEmpty()||service.lines().isEmpty());}
    private Alert messageDialog(Alert.AlertType type,String title,String text,ButtonType... buttons){
        Alert dialog=new Alert(type);dialog.setTitle(title);dialog.setHeaderText(null);
        dialog.getButtonTypes().setAll(buttons);
        styleDialog(dialog);
        String message=text==null?"":text;
        dialog.getDialogPane().setContentText(message);
        Label content=new Label(message);content.setWrapText(true);content.getStyleClass().add("dialog-message");
        content.setPrefWidth(460);content.setMaxWidth(Double.MAX_VALUE);
        ScrollPane scroll=new ScrollPane(content);scroll.getStyleClass().add("dialog-message-scroll");
        scroll.setFitToWidth(true);scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        int rows=Arrays.stream(message.split("\\R",-1)).mapToInt(line->Math.max(1,(line.length()+64)/65)).sum();
        scroll.setPrefViewportHeight(Math.min(280,Math.max(42,rows*20+10)));
        dialog.getDialogPane().setContent(scroll);
        return dialog;
    }
    private void styleDialog(Alert dialog){
        DialogPane pane=dialog.getDialogPane();
        pane.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/com/warehousesale/pos/pos.css")).toExternalForm());
        pane.getStyleClass().add("pos-dialog");
        pane.setMinWidth(380);pane.setPrefWidth(540);pane.setMaxWidth(640);
        if(stage!=null)dialog.initOwner(stage);
    }
    private boolean confirm(String title,String text){return messageDialog(Alert.AlertType.CONFIRMATION,title,text,ButtonType.YES,ButtonType.NO).showAndWait().orElse(ButtonType.NO)==ButtonType.YES;}
    private void error(String title,String text){messageDialog(Alert.AlertType.ERROR,title,text,ButtonType.OK).showAndWait();}
    private void alert(String title,String text){messageDialog(Alert.AlertType.INFORMATION,title,text,ButtonType.OK).showAndWait();}
    private static String money(BigDecimal n){return "$"+n.setScale(2).toPlainString();}
}
