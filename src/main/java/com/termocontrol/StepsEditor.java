package com.termocontrol;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Таблиця кроків протоколу з кнопками «+ Крок» / «− Крок».
 * Використовується і у вкладці «Протоколи», і у вікні зміни кроків під час виконання.
 *
 * Правила:
 *  - editable = false → усе тільки для перегляду;
 *  - крок 0 видалити не можна, а його «відхилення» не використовується;
 *  - currentStep ≥ 0 (виконання йде): кроки до поточного заблоковані,
 *    поточний можна лише змінювати (не видаляти), після нього — усе дозволено;
 *  - «+ Крок» вставляє новий крок ПІСЛЯ вибраного (якщо нічого не вибрано — в кінець).
 */
public class StepsEditor extends VBox {

    private static final StringConverter<Double> NUMBER = new StringConverter<>() {
        @Override public String toString(Double v) { return v == null ? "" : Ui.num(v); }
        @Override public Double fromString(String s) {
            try { return Ui.parse(s); } catch (NumberFormatException e) { return null; }
        }
    };

    /** Час вводиться й показується як ГГ:ХВ:СС, всередині зберігається в секундах. */
    private static final StringConverter<Long> TIME = new StringConverter<>() {
        @Override public String toString(Long seconds) { return seconds == null ? "" : Ui.duration(seconds); }
        @Override public Long fromString(String s) { return Ui.parseTime(s); }   // null, якщо формат неправильний
    };

    private final AppLog log;
    private final ObservableList<Protocol.Step> steps = FXCollections.observableArrayList();
    private final TableView<Protocol.Step> table = new TableView<>(steps);
    private final BooleanProperty editable = new SimpleBooleanProperty(false);
    private final IntegerProperty currentStep = new SimpleIntegerProperty(-1);
    private final Button addBtn = new Button("+ Крок");
    private final Button removeBtn = new Button("− Крок");

    public StepsEditor(AppLog log) {
        super(8);
        this.log = log;

        table.setEditable(true);
        table.setPlaceholder(new Label("Немає кроків"));
        table.setPrefHeight(200);
        table.getColumns().add(indexColumn());
        final String notNumber = "Введіть невід'ємне число";
        table.getColumns().add(column("Цільова T, °C", 150, 0, Protocol.Step::target, Protocol.Step::withTarget,
                NUMBER, v -> v >= 0, notNumber));
        table.getColumns().add(column("Час (ГГ:ХВ:СС)", 150, 1, Protocol.Step::timeSec, Protocol.Step::withTime,
                TIME, v -> v >= 0, "Час вводиться як ГГ:ХВ:СС, наприклад 01:30:00"));
        table.getColumns().add(column("Макс. відхилення, °C", 190, 2, Protocol.Step::maxDeviation, Protocol.Step::withDeviation,
                NUMBER, v -> v >= 0, notNumber));
        table.setRowFactory(tv -> {
            TableRow<Protocol.Step> row = new TableRow<>() {
                @Override protected void updateItem(Protocol.Step s, boolean empty) {
                    super.updateItem(s, empty);
                    restyle(this);
                }
            };
            row.indexProperty().addListener(o -> restyle(row));
            return row;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        addBtn.setOnAction(e -> addStep());
        removeBtn.setOnAction(e -> removeStep());

        Label hint = new Label("Крок 0 — очікування: чекає, поки температура стане не нижчою за задану; "
                + "«Час» (ГГ:ХВ:СС) — максимальний час очікування (інакше помилка). Далі: плавний перехід від температури "
                + "попереднього кроку до заданої за вказаний час; «Відхилення» — межа, після якої аварійне відключення.");
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);   // не стискати текст, стискається таблиця
        hint.getStyleClass().add("hint");

        getChildren().addAll(table, new HBox(8, addBtn, removeBtn), hint);

        table.getSelectionModel().selectedIndexProperty().addListener(o -> updateButtons());
        editable.addListener(o -> { updateButtons(); table.refresh(); });
        currentStep.addListener(o -> { updateButtons(); table.refresh(); });
        updateButtons();
    }

    // ---------- публічний інтерфейс ----------

    public void setSteps(List<Protocol.Step> list) {
        steps.setAll(list);
        table.getSelectionModel().clearSelection();
        updateButtons();
    }

    public List<Protocol.Step> getSteps() { return List.copyOf(steps); }

    public BooleanProperty editableProperty() { return editable; }

    /** Номер кроку, що виконується зараз; -1 — виконання не йде. */
    public IntegerProperty currentStepProperty() { return currentStep; }

    // ---------- дії ----------

    private void addStep() {
        int selected = table.getSelectionModel().getSelectedIndex();
        int at = selected < 0 ? steps.size() : selected + 1;
        if (steps.isEmpty()) {
            steps.add(new Protocol.Step(0, 0, 0));
            at = 1;
        }
        Protocol.Step previous = steps.get(at - 1);
        steps.add(at, new Protocol.Step(previous.target(), 600, 10));
        table.getSelectionModel().select(at);
        table.refresh();
    }

    private void removeStep() {
        int selected = table.getSelectionModel().getSelectedIndex();
        if (selected <= 0 || selected <= currentStep.get()) return;
        steps.remove(selected);
        table.refresh();
    }

    private void updateButtons() {
        int selected = table.getSelectionModel().getSelectedIndex();
        int current = currentStep.get();
        addBtn.setDisable(!editable.get() || (selected >= 0 && selected < current));
        removeBtn.setDisable(!editable.get() || selected <= 0 || selected <= current);
    }

    /** Чи можна редагувати комірку (рядок, стовпець 0=T, 1=час, 2=відхилення). */
    private boolean canEdit(int row, int column) {
        if (!editable.get() || row < 0) return false;
        if (currentStep.get() >= 0 && row < currentStep.get()) return false;   // виконані кроки
        return !(row == 0 && column == 2);                                      // у кроку 0 відхилення немає
    }

    // ---------- стовпці ----------

    private TableColumn<Protocol.Step, Protocol.Step> indexColumn() {
        TableColumn<Protocol.Step, Protocol.Step> col = new TableColumn<>("№");
        col.setSortable(false);
        col.setPrefWidth(90);
        col.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue()));
        col.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(Protocol.Step s, boolean empty) {
                super.updateItem(s, empty);
                setText(empty ? null : (getIndex() == 0 ? "0 (старт)" : String.valueOf(getIndex())));
            }
        });
        return col;
    }

    private <T> TableColumn<Protocol.Step, T> column(String title, double width, int columnIndex,
                                                     Function<Protocol.Step, T> getter,
                                                     BiFunction<Protocol.Step, T, Protocol.Step> setter,
                                                     StringConverter<T> converter, Predicate<T> valid, String error) {
        TableColumn<Protocol.Step, T> col = new TableColumn<>(title);
        col.setSortable(false);
        col.setPrefWidth(width);
        col.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(getter.apply(cd.getValue())));
        col.setCellFactory(c -> new StepCell<>(converter, columnIndex));
        col.setOnEditCommit(ev -> {
            T value = ev.getNewValue();
            if (value == null || !valid.test(value)) {
                log.warn(error);
                table.refresh();
                return;
            }
            steps.set(ev.getTablePosition().getRow(), setter.apply(ev.getRowValue(), value));
        });
        return col;
    }

    /** Комірка кроку: зберігається без Enter, а заблоковані комірки не редагуються. */
    private class StepCell<T> extends FocusCommitCell<Protocol.Step, T> {
        private final int column;

        StepCell(StringConverter<T> converter, int column) {
            super(converter);
            this.column = column;
        }

        @Override protected boolean canEdit() {
            return StepsEditor.this.canEdit(getIndex(), column);
        }

        @Override public void updateItem(T item, boolean empty) {
            super.updateItem(item, empty);
            if (!empty && column == 2 && getIndex() == 0) setText("—");
        }
    }

    private void restyle(TableRow<Protocol.Step> row) {
        row.getStyleClass().removeAll("step-done", "step-current");
        int current = currentStep.get();
        if (row.isEmpty() || current < 0) return;
        if (row.getIndex() < current) row.getStyleClass().add("step-done");
        else if (row.getIndex() == current) row.getStyleClass().add("step-current");
    }
}
