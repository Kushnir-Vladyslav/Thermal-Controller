package com.termocontrol;


import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Tab;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.function.Function;

/** Вкладка «Історія»: таблиця попередніх запусків. */
public class HistoryTab extends Tab {

    public record Entry(String date, String protocol, String duration, String status) {}

    private final ObservableList<Entry> items = FXCollections.observableArrayList(
            new Entry("2026-10-27 14:05", "Відпал 500 °C", "02:15:00", "Завершено"),
            new Entry("2026-10-28 10:30", "Швидкий нагрів", "00:40:12", "Зупинено вручну")
    );

    public HistoryTab() {
        super("Історія");
        setClosable(false);

        TableView<Entry> table = new TableView<>(items);
        table.getColumns().add(column("Дата", Entry::date));
        table.getColumns().add(column("Протокол", Entry::protocol));
        table.getColumns().add(column("Тривалість", Entry::duration));
        table.getColumns().add(column("Статус", Entry::status));

        Button openBtn = new Button("Відкрити графік");
        openBtn.setOnAction(e -> {
            Entry selected = table.getSelectionModel().getSelectedItem();
            // TODO: завантажити збережені дані запуску і показати на графіку
            System.out.println("Відкрити: " + selected);
        });

        Button deleteBtn = new Button("Видалити");
        deleteBtn.setOnAction(e -> {
            Entry selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) items.remove(selected);
        });

        // кнопки активні лише коли щось вибрано
        openBtn.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        deleteBtn.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());

        VBox root = new VBox(10, table, new HBox(8, openBtn, deleteBtn));
        VBox.setVgrow(table, Priority.ALWAYS);
        root.setPadding(new Insets(10));
        setContent(root);
    }

    /** Викликати, коли запуск завершився, щоб додати його в історію. */
    public void addEntry(Entry entry) {
        items.add(0, entry);
    }

    private TableColumn<Entry, String> column(String title, Function<Entry, String> getter) {
        TableColumn<Entry, String> col = new TableColumn<>(title);
        col.setPrefWidth(180);
        col.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(getter.apply(c.getValue())));
        return col;
    }
}

