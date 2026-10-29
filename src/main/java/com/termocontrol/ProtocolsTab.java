package com.termocontrol;


import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.converter.DoubleStringConverter;

import java.util.function.Function;

/** Вкладка «Протоколи»: зліва список, справа редактор вибраного протоколу. */
public class ProtocolsTab extends Tab {

    public ProtocolsTab(ObservableList<Protocol> protocols) {
        super("Протоколи");
        setClosable(false);

        // ---------- ліва частина: список ----------
        ListView<Protocol> list = new ListView<>(protocols);
        Button newBtn = new Button("Новий");
        Button deleteBtn = new Button("Видалити");
        VBox left = new VBox(8, list, new HBox(8, newBtn, deleteBtn));
        VBox.setVgrow(list, Priority.ALWAYS);
        left.setPadding(new Insets(10));

        // ---------- права частина: редактор ----------
        TextField nameField = new TextField();
        TableView<Protocol.Step> stepsTable = new TableView<>();
        stepsTable.setEditable(true); // клік-клік по комірці → редагування
        stepsTable.getColumns().add(column("Цільова T, °C", Protocol.Step::targetTempProperty));
        stepsTable.getColumns().add(column("Швидкість, °C/хв", Protocol.Step::rampRateProperty));
        stepsTable.getColumns().add(column("Витримка, хв", Protocol.Step::holdMinutesProperty));

        Button addStepBtn = new Button("+ Крок");
        Button removeStepBtn = new Button("− Крок");
        Button saveBtn = new Button("Зберегти");

        VBox editor = new VBox(8,
                new Label("Назва протоколу"), nameField,
                new Label("Кроки"), stepsTable,
                new HBox(8, addStepBtn, removeStepBtn, saveBtn));
        VBox.setVgrow(stepsTable, Priority.ALWAYS);
        editor.setPadding(new Insets(10));
        editor.setDisable(true); // поки нічого не вибрано

        SplitPane split = new SplitPane(left, editor);
        split.setDividerPositions(0.3);
        setContent(split);

        // ---------- логіка ----------
        // При виборі протоколу прив'язуємо до нього поля редактора.
        // Зміни в полі одразу потрапляють в об'єкт (список теж оновиться).
        list.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) -> {
            if (old != null) {
                nameField.textProperty().unbindBidirectional(old.nameProperty());
            }
            if (selected != null) {
                nameField.textProperty().bindBidirectional(selected.nameProperty());
                stepsTable.setItems(selected.getSteps());
            } else {
                nameField.clear();
                stepsTable.setItems(FXCollections.observableArrayList());
            }
            editor.setDisable(selected == null);
        });

        newBtn.setOnAction(e -> {
            Protocol p = new Protocol("Новий протокол");
            p.getSteps().add(new Protocol.Step(100, 5, 10));
            protocols.add(p);
            list.getSelectionModel().select(p);
            nameField.requestFocus();
            nameField.selectAll();
        });

        deleteBtn.setOnAction(e -> {
            Protocol selected = list.getSelectionModel().getSelectedItem();
            if (selected != null) protocols.remove(selected);
        });

        addStepBtn.setOnAction(e -> {
            Protocol selected = list.getSelectionModel().getSelectedItem();
            if (selected != null) selected.getSteps().add(new Protocol.Step(100, 5, 10));
        });

        removeStepBtn.setOnAction(e -> {
            Protocol.Step step = stepsTable.getSelectionModel().getSelectedItem();
            Protocol selected = list.getSelectionModel().getSelectedItem();
            if (step != null && selected != null) selected.getSteps().remove(step);
        });

        saveBtn.setOnAction(e -> {
            // TODO: зберегти протоколи у файл (JSON тощо)
            System.out.println("Зберегти протоколи (поки що заглушка)");
        });

        deleteBtn.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
    }

    private TableColumn<Protocol.Step, Double> column(String title,
                                                      Function<Protocol.Step, javafx.beans.property.DoubleProperty> property) {
        TableColumn<Protocol.Step, Double> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> property.apply(c.getValue()).asObject());
        col.setCellFactory(TextFieldTableCell.forTableColumn(new DoubleStringConverter()));
        col.setPrefWidth(150);
        return col;
    }
}