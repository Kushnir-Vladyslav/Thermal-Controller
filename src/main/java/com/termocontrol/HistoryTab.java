package com.termocontrol;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.converter.DefaultStringConverter;

import java.util.function.Function;

/** Вкладка «Історія»: усі запуски, відсортовані за batch-номером. Опис можна редагувати подвійним кліком. */
public class HistoryTab extends Tab {

    private final AppState state;

    public HistoryTab(AppState state) {
        super("Історія");
        this.state = state;
        setClosable(false);

        TableView<HistoryEntry> table = new TableView<>();
        table.setEditable(true);
        table.setPlaceholder(new Label("Історія порожня"));

        // SortedList: сортування лише для показу, самі дані не переставляються
        SortedList<HistoryEntry> sorted = new SortedList<>(state.history);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);

        TableColumn<HistoryEntry, Integer> batchCol = column("Batch №", 100, HistoryEntry::batch);
        table.getColumns().add(batchCol);
        table.getColumns().add(column("Протокол №", 115, HistoryEntry::protocolNumber));
        table.getColumns().add(column("Назва протоколу", 200, HistoryEntry::protocolName));
        table.getColumns().add(column("Початок", 150, HistoryEntry::startedAt));
        table.getColumns().add(column("Тривалість", 100, e -> Ui.duration(e.durationSec())));
        table.getColumns().add(column("Статус", 140, HistoryEntry::status));
        table.getColumns().add(descriptionColumn());

        batchCol.setSortType(TableColumn.SortType.DESCENDING);   // найновіші зверху; клік по заголовку змінює порядок
        table.getSortOrder().add(batchCol);

        Button openBtn = new Button("Перегляд");
        openBtn.setOnAction(e -> HistoryViewer.show(state, table.getSelectionModel().getSelectedItem()));

        Button deleteBtn = new Button("Видалити");
        deleteBtn.setOnAction(e -> deleteSelected(table));

        openBtn.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        deleteBtn.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());

        VBox root = new VBox(10, table, new HBox(8, openBtn, deleteBtn));
        VBox.setVgrow(table, Priority.ALWAYS);
        root.setPadding(new Insets(10));
        setContent(root);
    }

    private <T> TableColumn<HistoryEntry, T> column(String title, double width, Function<HistoryEntry, T> getter) {
        TableColumn<HistoryEntry, T> col = new TableColumn<>(title);
        col.setPrefWidth(width);
        col.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(getter.apply(cd.getValue())));
        return col;
    }

    private TableColumn<HistoryEntry, String> descriptionColumn() {
        TableColumn<HistoryEntry, String> col = column("Опис", 360, HistoryEntry::description);
        col.setCellFactory(c -> new FocusCommitCell<>(new DefaultStringConverter()));
        col.setOnEditCommit(ev -> {
            int index = state.history.indexOf(ev.getRowValue());
            if (index < 0) return;
            state.history.set(index, ev.getRowValue().withDescription(ev.getNewValue()));
            state.saveHistory();
        });
        return col;
    }

    private void deleteSelected(TableView<HistoryEntry> table) {
        HistoryEntry entry = table.getSelectionModel().getSelectedItem();
        if (entry == null) return;
        if (entry.batch() == state.activeBatch.get()) {
            state.log.warn("Цей запуск ще виконується — видалити його не можна");
            return;
        }
        if (!Ui.confirm(state, "Видалення", "Видалити з історії batch №" + entry.batch() + " разом з даними графіка?")) return;
        state.history.remove(entry);
        state.saveHistory();
        state.deleteBatchData(entry.batch());
        state.log.info("Batch №" + entry.batch() + " видалено з історії");
    }
}
