package com.warehousesale.pos;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.*;
import javafx.geometry.*;
import javafx.print.PrinterJob;
import javafx.print.PageLayout;
import javafx.scene.*;
import javafx.scene.control.*;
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
    private Label catalogStatus, message, subtotal, gst, total; private TextField scan; private Button completionButton; private Stage stage; private Tab checkoutTab; private TabPane tabPane;
    @Override public void start(Stage primaryStage) {
        stage=primaryStage;
        try { Path dir=Path.of(System.getProperty("user.home"),".warehouse-sale-pos");Files.createDirectories(dir);repository=new PosRepository(dir.resolve("pos.db"));statistics=new SalesStatistics(repository);service=new SaleService(repository,catalog); }
        catch(Exception e){alert("Database error",e.getMessage());return;}
        checkoutTab=checkoutTab();tabPane=new TabPane(checkoutTab,stashTab(),historyTab(),statsTab(),settingsTab());tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Scene scene=new Scene(tabPane,1050,700);stage.setTitle("Warehouse Sale POS");stage.setScene(scene);stage.show();refresh();
    }
    private Tab checkoutTab(){
        Tab tab=new Tab("Checkout");tab.setOnSelectionChanged(e->{if(tab.isSelected())focusScanner();});BorderPane root=new BorderPane();VBox top=new VBox(8);top.setPadding(new Insets(12));Button choose=new Button("Select product CSV…");choose.setOnAction(e->chooseCsv());catalogStatus=new Label("No product file loaded. Select a CSV to enable scanning.");HBox topRow=new HBox(12,choose,catalogStatus);top.getChildren().add(topRow);scan=new TextField();scan.setPromptText("Scan barcode and press Enter");scan.setOnAction(e->{String code=scan.getText();boolean ok=service.scan(code);message.setText(ok?"Added "+code:"No matching product for barcode: "+code);scan.clear();refresh();focusScanner();});top.getChildren().add(scan);root.setTop(top);
        table=new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        TableColumn<SaleLine,String> name=new TableColumn<>("Product");
        name.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(v.getValue().name()));
        name.setPrefWidth(340);
        TableColumn<SaleLine,String> barcode=new TableColumn<>("Barcode");
        barcode.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(v.getValue().barcode()));
        barcode.setPrefWidth(180);
        TableColumn<SaleLine,String> price=new TableColumn<>("Unit price");
        price.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(money(v.getValue().unitPrice())));
        price.setPrefWidth(110);
        TableColumn<SaleLine,SaleLine> qty=new TableColumn<>("Quantity");
        qty.setCellValueFactory(v->new javafx.beans.property.SimpleObjectProperty<>(v.getValue()));
        qty.setCellFactory(v->quantityCell());
        qty.setPrefWidth(190);
        TableColumn<SaleLine,String> lineTotal=new TableColumn<>("Line total");
        lineTotal.setCellValueFactory(v->new javafx.beans.property.SimpleStringProperty(money(v.getValue().lineTotal())));
        lineTotal.setPrefWidth(110);
        TableColumn<SaleLine,SaleLine> remove=new TableColumn<>("Remove");
        remove.setCellValueFactory(v->new javafx.beans.property.SimpleObjectProperty<>(v.getValue()));
        remove.setCellFactory(v->new TableCell<>() {
            private final Button button=new Button("×");
            {button.setAccessibleText("Remove item");button.setOnAction(e->{SaleLine line=getItem();if(line!=null){service.remove(line.barcode());message.setText("Item removed");refresh();focusScanner();}});}
            @Override protected void updateItem(SaleLine line,boolean empty){super.updateItem(line,empty);setGraphic(empty?null:button);}
        });
        remove.setPrefWidth(80);
        table.getColumns().addAll(name,barcode,price,qty,lineTotal,remove);
        root.setCenter(table);

        VBox bottom=new VBox(8);bottom.setPadding(new Insets(12));message=new Label("Ready");
        subtotal=new Label();gst=new Label();total=new Label();
        total.setStyle("-fx-font-size: 22px; -fx-font-weight: bold;");
        VBox taxBreakdown=new VBox(4,subtotal,gst);
        taxBreakdown.setAlignment(Pos.CENTER_RIGHT);
        HBox sums=new HBox(28,taxBreakdown,total);
        sums.setAlignment(Pos.CENTER_RIGHT);
        Button cancel=new Button("Cancel sale");cancel.setOnAction(e->{if(confirm("Cancel sale?","Clear the active sale?")){service.cancel();message.setText("Sale cancelled");refresh();}focusScanner();});
        Button stash=new Button("Stash sale");stash.setOnAction(e->{try{service.stash();message.setText("Sale stashed");refresh();}catch(Exception ex){alert("Cannot stash",ex.getMessage());}finally{focusScanner();}});
        completionButton=new Button("Complete sale");completionButton.setOnAction(e->completeSale());
        HBox actions=new HBox(10,stash,cancel,completionButton);actions.setAlignment(Pos.CENTER_RIGHT);
        bottom.getChildren().addAll(message,sums,actions);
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
        TextField search=new TextField();
        search.setPromptText("Search stash number");
        Runnable filter=()->{
            String query=search.getText().trim().toLowerCase(Locale.ROOT);
            list.getItems().setAll(allStashes.stream()
                    .filter(sale->sale.id().toLowerCase(Locale.ROOT).contains(query)).toList());
            details.clear();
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
            {HBox.setHgrow(summary,Priority.ALWAYS);summary.setMaxWidth(Double.MAX_VALUE);
                checkbox.setAccessibleText("Select stash for resume or deletion");
                checkbox.setOnAction(e->{StashRecord sale=getItem();if(sale!=null){
                    if(checkbox.isSelected())checkedStashes.add(sale.id());else checkedStashes.remove(sale.id());
                }});
                remove.setAccessibleText("Delete stash");
                remove.setOnAction(e->{StashRecord sale=getItem();if(sale!=null)deleteStashes(List.of(sale.id()),reload);});}
            @Override protected void updateItem(StashRecord sale,boolean empty){super.updateItem(sale,empty);
                if(empty||sale==null){setGraphic(null);return;}
                checkbox.setSelected(checkedStashes.contains(sale.id()));
                summary.setText("Stash #"+sale.id().substring(0,8).toUpperCase(Locale.ROOT)+" · "+ReceiptFormatter.formatDateTime(sale.createdAt()));
                setGraphic(row);
            }
        });
        Button resume=new Button("Resume selected");
        resume.setOnAction(e->{
            if(checkedStashes.size()!=1){
                error("Cannot resume",checkedStashes.isEmpty()
                        ?"Check one stashed sale to resume."
                        :"Only one stashed sale can be resumed at a time. Uncheck the others.");
                return;
            }
            String id=checkedStashes.iterator().next();
            try{repository.resumeStash(id);service=new SaleService(repository,catalog);refresh();message.setText("Stashed sale resumed");tabPane.getSelectionModel().select(checkoutTab);focusScanner();reload.run();}
            catch(Exception ex){alert("Cannot resume",ex.getMessage());}
        });
        Button deleteSelected=new Button("Delete selected");
        deleteSelected.setOnAction(e->{List<String> ids=allStashes.stream().map(StashRecord::id).filter(checkedStashes::contains).toList();deleteStashes(ids,reload);});
        Button deleteAll=new Button("Delete all");
        deleteAll.setOnAction(e->{List<String> ids=allStashes.stream().map(StashRecord::id).toList();deleteStashes(ids,reload);});
        Button refresh=new Button("Refresh");refresh.setOnAction(e->reload.run());
        VBox left=new VBox(10,new HBox(8,resume,deleteSelected,deleteAll,refresh),list);
        VBox.setVgrow(list,Priority.ALWAYS);
        BorderPane page=new BorderPane();
        HBox searchBar=new HBox(8,new Label("Stash number"),search);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        searchBar.setPadding(new Insets(12,12,0,12));
        HBox.setHgrow(search,Priority.ALWAYS);
        page.setTop(searchBar);
        page.setCenter(splitPage(left,details));
        tab.setContent(page);return tab;
    }
    private void deleteStashes(List<String> ids,Runnable reload){
        if(ids.isEmpty())return;
        String prompt=ids.size()==1?"Delete this stashed sale?":"Delete "+ids.size()+" stashed sales?";
        if(!confirm("Delete stashed sales?",prompt))return;
        try{repository.deleteStashes(ids);reload.run();}catch(Exception ex){alert("Cannot delete stashed sales",ex.getMessage());}
    }
    private Tab historyTab(){
        Tab tab=new Tab("History");
        ListView<CompletedSale> list=new ListView<>();
        List<CompletedSale> allSales=new ArrayList<>();
        Set<String> checkedSales=new HashSet<>();
        TextArea details=detailsArea();
        TextField search=new TextField();search.setPromptText("Search receipt number");
        DatePicker from=new DatePicker(),to=new DatePicker();
        Label filterError=new Label();filterError.setStyle("-fx-text-fill: #b00020;");
        Runnable filter=()->{
            try{
                list.getItems().setAll(HistoryFilter.apply(allSales,search.getText(),from.getValue(),to.getValue()));
                filterError.setText("");
            }catch(IllegalArgumentException ex){list.getItems().clear();filterError.setText(ex.getMessage());}
            details.clear();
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
            {HBox.setHgrow(summary,Priority.ALWAYS);summary.setMaxWidth(Double.MAX_VALUE);
                checkbox.setAccessibleText("Select receipt for printing or deletion");
                checkbox.setOnAction(e->{CompletedSale sale=getItem();if(sale!=null){
                    if(checkbox.isSelected())checkedSales.add(sale.id());else checkedSales.remove(sale.id());
                }});
                remove.setAccessibleText("Delete completed sale");
                remove.setOnAction(e->{CompletedSale sale=getItem();if(sale!=null)deleteSales(List.of(sale.id()),reload);});}
            @Override protected void updateItem(CompletedSale sale,boolean empty){super.updateItem(sale,empty);
                if(empty||sale==null){setGraphic(null);return;}
                checkbox.setSelected(checkedSales.contains(sale.id()));
                summary.setText("Receipt #"+sale.id().substring(0,8).toUpperCase(Locale.ROOT)+" · "+ReceiptFormatter.formatDateTime(sale.completedAt()));
                setGraphic(row);
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((obs,oldSale,sale)->details.setText(sale==null?"":ReceiptFormatter.receipt(sale)));
        tab.setOnSelectionChanged(e->{if(tab.isSelected())reload.run();});
        Button refresh=new Button("Refresh");refresh.setOnAction(e->reload.run());
        Button print=new Button("Print receipt");print.setOnAction(e->{
            if(checkedSales.size()!=1){error("Cannot print receipt",checkedSales.isEmpty()
                    ?"Check one receipt to print."
                    :"Only one receipt can be printed at a time. Uncheck the others.");return;}
            allSales.stream().filter(sale->checkedSales.contains(sale.id())).findFirst()
                    .ifPresent(sale->printText(ReceiptFormatter.receipt(sale)));
        });
        Button deleteSelected=new Button("Delete selected");
        deleteSelected.setOnAction(e->deleteSales(allSales.stream().map(CompletedSale::id).filter(checkedSales::contains).toList(),reload));
        Button deleteAll=new Button("Delete all");
        deleteAll.setOnAction(e->deleteSales(allSales.stream().map(CompletedSale::id).toList(),reload));
        VBox left=new VBox(10,new HBox(8,print,deleteSelected,deleteAll,refresh),list);VBox.setVgrow(list,Priority.ALWAYS);
        BorderPane page=new BorderPane();
        Button clearDates=new Button("Clear dates");
        clearDates.setOnAction(e->{from.setValue(null);to.setValue(null);});
        HBox filters=new HBox(8,new Label("Receipt number"),search,new Label("From"),from,new Label("To"),to,clearDates);
        filters.setAlignment(Pos.CENTER_LEFT);filters.setPadding(new Insets(12,12,0,12));HBox.setHgrow(search,Priority.ALWAYS);
        page.setTop(new VBox(4,filters,filterError));page.setCenter(splitPage(left,details));
        tab.setContent(page);return tab;
    }
    private void deleteSales(List<String> ids,Runnable reload){
        if(ids.isEmpty())return;
        String prompt=ids.size()==1?"Delete this completed sale?":"Delete "+ids.size()+" completed sales?";
        if(!confirm("Delete completed sales?",prompt+" This removes them from history and statistics."))return;
        try{repository.deleteSales(ids);reload.run();}catch(Exception ex){alert("Cannot delete completed sales",ex.getMessage());}
    }
    private TextArea detailsArea(){TextArea area=new TextArea();area.setEditable(false);area.setWrapText(false);area.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 14px;");area.setPromptText("Select a transaction to view its details");return area;}
    private SplitPane splitPage(Node left,Node right){SplitPane pane=new SplitPane(left,right);pane.setDividerPositions(0.5);pane.setPadding(new Insets(12));return pane;}
    private Tab statsTab(){
        Tab tab=new Tab("Summary");
        VBox box=new VBox(12);box.setPadding(new Insets(16));
        DatePicker from=new DatePicker(),to=new DatePicker();
        Label status=new Label();
        status.setStyle("-fx-text-fill: #b00020;");
        TableView<ItemRanking> items=new TableView<>();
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
        Label revenueTotal=new Label(),gstTotal=new Label(),collectedTotal=new Label();
        VBox totals=new VBox(2,
                summaryTotalRow("Total revenue before GST",revenueTotal,name,quantity,revenue),
                summaryTotalRow("Total GST collected",gstTotal,name,quantity,revenue),
                summaryTotalRow("Total amount collected",collectedTotal,name,quantity,revenue));
        totals.setStyle("-fx-border-color: #cccccc transparent transparent transparent; -fx-padding: 8 0 0 0;");
        Runnable reload=()->{
            try{
                SalesSummary summary=statistics.summary(from.getValue(),to.getValue());
                StatsSnapshot amount=summary.totals();
                revenueTotal.setText(money(amount.subtotal()));
                gstTotal.setText(money(amount.gst()));
                collectedTotal.setText(money(amount.total()));
                status.setStyle("-fx-text-fill: #333333;");
                status.setText("Transactions: "+amount.transactionCount());
                items.getItems().setAll(summary.items());items.sort();
            }catch(IllegalArgumentException ex){
                revenueTotal.setText("");gstTotal.setText("");collectedTotal.setText("");items.getItems().clear();
                status.setStyle("-fx-text-fill: #b00020;");status.setText(ex.getMessage());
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
                String period=summary.from()==null&&summary.to()==null?"all transactions"
                        :"from "+summaryPeriodDate(summary.from())+" to "+summaryPeriodDate(summary.to());
                if(confirm("Print sales summary?","Print the sales summary for "+period+"?"))
                    printText(ReceiptFormatter.summary(summary));
            }catch(IllegalArgumentException ex){error("Invalid date range",ex.getMessage());}
        });
        Button export=new Button("Export sales report");export.setOnAction(e->{
            try{
                SalesSummary summary=statistics.summary(from.getValue(),to.getValue());
                FileChooser chooser=new FileChooser();chooser.setTitle("Save sales report CSV");
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV files","*.csv"));
                chooser.setInitialFileName(SalesReportCsv.suggestedFileName(summary.from(),summary.to()));
                java.io.File file=chooser.showSaveDialog(stage);
                if(file==null)return;
                String report=SalesReportCsv.format(summary,repository.listSales());
                Files.writeString(file.toPath(),report,StandardCharsets.UTF_8);
                alert("Sales report saved",file.getAbsolutePath());
            }catch(IllegalArgumentException ex){error("Invalid date range",ex.getMessage());}
            catch(IOException ex){error("Could not save sales report",ex.getMessage());}
        });
        HBox dates=new HBox(8,new Label("From"),from,new Label("To"),to,today,all,refresh);
        dates.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().addAll(dates,status,new Label("Item sales summary"),items,totals,new HBox(8,print,export));
        VBox.setVgrow(items,Priority.ALWAYS);
        tab.setContent(box);tab.setOnSelectionChanged(e->{if(tab.isSelected())reload.run();});reload.run();return tab;
    }
    private HBox summaryTotalRow(String title,Label amount,TableColumn<?,?> name,
                                 TableColumn<?,?> quantity,TableColumn<?,?> revenue){
        Label label=new Label(title);
        label.prefWidthProperty().bind(name.widthProperty().add(quantity.widthProperty()));
        label.setAlignment(Pos.CENTER_RIGHT);
        amount.prefWidthProperty().bind(revenue.widthProperty());
        amount.setAlignment(Pos.CENTER_RIGHT);
        return new HBox(label,amount);
    }
    private static String summaryPeriodDate(LocalDate date){return date==null?"all dates":date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));}
    private void chooseCsv(){FileChooser fc=new FileChooser();fc.setTitle("Select product CSV");fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV files","*.csv"));java.io.File f=fc.showOpenDialog(stage);if(f==null)return;try{CatalogLoadResult result=new CsvCatalogLoader().load(f.toPath());if(!result.usable()){alert("CSV has no usable products",String.join("\n",result.diagnostics()));return;}catalog=result.products();source=f.toPath();service=new SaleService(repository,catalog);catalogStatus.setText("Loaded "+source+" · "+catalog.size()+" products");String d=result.diagnostics().isEmpty()?"No row issues":String.join("\n",result.diagnostics());message.setText("Catalog loaded. "+d);refresh();focusScanner();}catch(IOException ex){alert("Could not load CSV",ex.getMessage());}}
    private Tab settingsTab(){
        Tab tab=new Tab("Settings");
        VBox page=new VBox(12);page.setPadding(new Insets(16));
        Label heading=new Label("Payment methods");heading.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        Label guidance=new Label("Choose which payment methods are available when completing a sale.");
        ListView<String> methods=new ListView<>();methods.setPrefHeight(220);
        TextField name=new TextField();name.setPromptText("New payment method");name.setPrefWidth(260);
        Button add=new Button("Add");
        Runnable reload=()->methods.getItems().setAll(repository.listPaymentMethods());
        add.setOnAction(e->{try{repository.addPaymentMethod(name.getText());name.clear();reload.run();}catch(Exception ex){error("Cannot add payment method",ex.getMessage());}});
        name.setOnAction(e->add.fire());
        Button remove=new Button("Remove selected");
        remove.disableProperty().bind(methods.getSelectionModel().selectedItemProperty().isNull());
        remove.setOnAction(e->{String selected=methods.getSelectionModel().getSelectedItem();if(selected==null)return;
            try{repository.deletePaymentMethod(selected);reload.run();}catch(Exception ex){error("Cannot remove payment method",ex.getMessage());}});
        page.getChildren().addAll(heading,guidance,methods,new HBox(8,name,add,remove));
        tab.setContent(page);tab.setOnSelectionChanged(e->{if(tab.isSelected())reload.run();});reload.run();return tab;
    }
    private Optional<String> selectPaymentMethod(){
        List<String> available=repository.listPaymentMethods();
        if(available.isEmpty()){error("No payment methods","Add a payment method in Settings before completing a sale.");return Optional.empty();}
        ComboBox<String> choice=new ComboBox<>(FXCollections.observableArrayList(available));
        choice.setPromptText("Select payment method");choice.setMaxWidth(Double.MAX_VALUE);
        Alert prompt=new Alert(Alert.AlertType.CONFIRMATION);prompt.setTitle("Payment method");prompt.setHeaderText("Select the payment method used");
        prompt.getButtonTypes().setAll(ButtonType.OK,ButtonType.CANCEL);
        prompt.getDialogPane().setContent(choice);
        Button proceed=(Button)prompt.getDialogPane().lookupButton(ButtonType.OK);
        proceed.disableProperty().bind(choice.valueProperty().isNull());
        return prompt.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK?Optional.of(choice.getValue()):Optional.empty();
    }
    private void completeSale(){try{if(catalog.isEmpty()){message.setText("Load a usable product CSV before completing a sale.");return;}if(service.lines().isEmpty()){alert("Empty sale","Scan at least one item before completing.");return;}Optional<String> payment=selectPaymentMethod();if(payment.isEmpty())return;if(!confirm("Complete sale?","Payment method: "+payment.get()+"\n\nClose this transaction?"))return;try{CompletedSale sale=service.complete(payment.get());message.setText("Sale saved. "+sale.id());refresh();if(confirm("Sale completed","Print receipt now?"))printText(ReceiptFormatter.receipt(sale));}catch(Exception ex){alert("Sale was not completed",ex.getMessage());}}finally{focusScanner();}}
    private void printText(String content){try{PrinterJob job=PrinterJob.createPrinterJob();if(job==null){alert("Printing unavailable","No local printer is available.");return;}if(!job.showPrintDialog(stage)){alert("Print cancelled","The sale data is unchanged.");return;}PageLayout layout=job.getJobSettings().getPageLayout();Font font=Font.font("Monospaced",9);List<String> lines=wrapAtWidth(content,font,Math.max(1,layout.getPrintableWidth()-16));double lineHeight=new Text("Ag").getLayoutBounds().getHeight()+2;int linesPerPage=Math.max(1,(int)((layout.getPrintableHeight()-lineHeight)/lineHeight));for(int start=0;start<lines.size();start+=linesPerPage){int end=Math.min(lines.size(),start+linesPerPage);Text node=new Text(String.join("\n",lines.subList(start,end)));node.setFont(font);node.setX(8);node.setY(font.getSize());if(!job.printPage(layout,new Group(node))){job.cancelJob();alert("Print failed","The printer rejected a page. The saved data is unchanged.");return;}}if(!job.endJob()){job.cancelJob();alert("Print failed","The printer could not finish the job. The saved data is unchanged.");return;}alert("Printing", "Sent to printer queue.");}catch(Exception e){alert("Print failed",e.getMessage());}}
    private static List<String> wrapAtWidth(String text,Font font,double maxWidth){List<String> wrapped=new ArrayList<>();for(String paragraph:text.split("\\R",-1)){if(paragraph.isEmpty()){wrapped.add("");continue;}String line="";for(int i=0;i<paragraph.length();i++){String next=line+paragraph.charAt(i);if(!line.isEmpty()&&measuredWidth(next,font)>maxWidth){wrapped.add(line);line="";}line+=paragraph.charAt(i);}wrapped.add(line);}return wrapped;}
    private static double measuredWidth(String value,Font font){Text text=new Text(value);text.setFont(font);return text.getLayoutBounds().getWidth();}
    private void focusScanner(){if(scan!=null&&!scan.isDisabled())Platform.runLater(scan::requestFocus);}
    private void refresh(){if(table!=null)table.getItems().setAll(service.lines());if(subtotal!=null){SaleTotals t=service.totals();subtotal.setText("Subtotal: "+money(t.subtotal()));gst.setText("GST (9%): "+money(t.gst()));total.setText("PAYABLE: "+money(t.total()));}if(scan!=null)scan.setDisable(catalog.isEmpty());if(completionButton!=null)completionButton.setDisable(catalog.isEmpty()||service.lines().isEmpty());}
    private boolean confirm(String title,String text){Alert a=new Alert(Alert.AlertType.CONFIRMATION,text,ButtonType.YES,ButtonType.NO);a.setTitle(title);a.setHeaderText(null);return a.showAndWait().orElse(ButtonType.NO)==ButtonType.YES;}
    private void error(String title,String text){Alert a=new Alert(Alert.AlertType.ERROR,text,ButtonType.OK);a.setTitle(title);a.setHeaderText(null);a.showAndWait();}
    private void alert(String title,String text){Alert a=new Alert(Alert.AlertType.INFORMATION,text,ButtonType.OK);a.setTitle(title);a.setHeaderText(null);a.showAndWait();}
    private static String money(BigDecimal n){return "$"+n.setScale(2).toPlainString();}
}
