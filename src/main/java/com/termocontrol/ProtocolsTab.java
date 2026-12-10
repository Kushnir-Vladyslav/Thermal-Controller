package com.termocontrol;

import javafx.beans.binding.BooleanBinding;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.Comparator;
import java.util.List;

/**
 * Вкладка «Протоколи». Зліва — список (№ і назва), справа — дві вкладки: «Інформація» і «Кроки».
 * Два режими: перегляд (поля тільки для читання) і редагування (після «Новий» / «Змінити»).
 */
public class ProtocolsTab extends Tab {

    private final AppState state;
    private final Device device;

    private final TableView<Protocol> table = new TableView<>();
    private final TextField numberField = new TextField();
    private final TextField nameField = new TextField();
    private final TextField operatorField = new TextField();
    private final TextField pField = new TextField();
    private final TextField iField = new TextField();
    private final TextField dField = new TextField();
    private final TextArea descriptionArea = new TextArea();
    private final StepsEditor stepsEditor;
    private final TabPane innerTabs = new TabPane();

    private final BooleanProperty editing = new SimpleBooleanProperty(false);
    /** Номер протоколу, який редагуємо; null — створюємо новий. */
    private Integer originalNumber;

    public ProtocolsTab(AppState state) {
        super("Протоколи");
        this.state = state;
        this.device = state.device;
        this.stepsEditor = new StepsEditor(state.log);
        setClosable(false);

        SplitPane split = new SplitPane(buildListPane(), buildEditorPane());
        split.setDividerPositions(0.32);
        setContent(split);

        // у режимі перегляду все лише для читання
        for (TextInputControl field : List.of(numberField, nameField, operatorField, pField, iField, dField, descriptionArea)) {
            field.editableProperty().bind(editing);
        }
        stepsEditor.editableProperty().bind(editing);

        table.getSelectionModel().selectedItemProperty().addListener((o, old, p) -> {
            if (!editing.get()) showProtocol(p);
        });
        showProtocol(null);
    }

    // =====================================================================
    //  Побудова інтерфейсу
    // =====================================================================

    private VBox buildListPane() {
        SortedList<Protocol> sorted = new SortedList<>(state.protocols, Comparator.comparingInt(Protocol::number).reversed());
        table.setItems(sorted);
        table.setPlaceholder(new Label("Протоколів ще немає"));

        TableColumn<Protocol, Integer> numberCol = new TableColumn<>("№");
        numberCol.setPrefWidth(60);
        numberCol.setSortable(false);
        numberCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue().number()));
        TableColumn<Protocol, String> nameCol = new TableColumn<>("Назва");
        nameCol.setPrefWidth(220);
        nameCol.setSortable(false);
        nameCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue().name()));
        table.getColumns().add(numberCol);
        table.getColumns().add(nameCol);
        table.disableProperty().bind(editing);   // під час редагування список заблоковано

        Button newBtn = new Button("Новий");
        Button editBtn = new Button("Змінити");
        Button deleteBtn = new Button("Видалити");
        Button loadBtn = new Button("Завантажити");
        newBtn.setOnAction(e -> startNew());
        editBtn.setOnAction(e -> startEdit());
        deleteBtn.setOnAction(e -> deleteSelected());
        loadBtn.setOnAction(e -> device.uploadProtocol(table.getSelectionModel().getSelectedItem()));

        BooleanBinding noSelection = table.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding runInProgress = Bindings.createBooleanBinding(
                () -> device.runState().get() != Device.RunState.IDLE, device.runState());
        newBtn.disableProperty().bind(editing);
        editBtn.disableProperty().bind(editing.or(noSelection));
        deleteBtn.disableProperty().bind(editing.or(noSelection));
        // «Завантажити» — тільки якщо пристрій підключено і зараз нічого не виконується
        loadBtn.disableProperty().bind(editing.or(noSelection).or(device.connected().not())
                .or(device.uploading()).or(runInProgress));

        VBox box = new VBox(8, table, new FlowPane(8, 8, newBtn, editBtn, deleteBtn, loadBtn));
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPadding(new Insets(10));
        box.setMinWidth(300);
        return box;
    }

    private VBox buildEditorPane() {
        Tab infoTab = new Tab("Інформація", buildInfoGrid());
        Tab stepsTab = new Tab("Кроки", stepsEditor);
        stepsEditor.setPadding(new Insets(12));
        infoTab.setClosable(false);
        stepsTab.setClosable(false);
        innerTabs.getTabs().addAll(infoTab, stepsTab);
        VBox.setVgrow(innerTabs, Priority.ALWAYS);

        Button saveBtn = new Button("Зберегти");
        Button cancelBtn = new Button("Скасувати");
        saveBtn.setDefaultButton(false);
        saveBtn.setOnAction(e -> save());
        cancelBtn.setOnAction(e -> cancel());
        HBox buttons = new HBox(8, saveBtn, cancelBtn);
        buttons.visibleProperty().bind(editing);
        buttons.managedProperty().bind(editing);

        VBox box = new VBox(8, innerTabs, buttons);
        box.setPadding(new Insets(10));
        return box;
    }

    private GridPane buildInfoGrid() {
        GridPane g = new GridPane();
        g.setHgap(10);
        g.setVgap(10);
        g.setPadding(new Insets(12));
        ColumnConstraints labels = new ColumnConstraints();
        labels.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        g.getColumnConstraints().addAll(labels, fields);

        numberField.setMaxWidth(120);
        for (TextField f : List.of(pField, iField, dField)) f.setPrefWidth(90);
        HBox pid = new HBox(8, new Label("P"), pField, new Label("I"), iField, new Label("D"), dField);
        pid.setAlignment(Pos.CENTER_LEFT);

        Label descriptionLabel = new Label("Опис");
        GridPane.setValignment(descriptionLabel, VPos.TOP);
        GridPane.setVgrow(descriptionArea, Priority.ALWAYS);   // опис займає весь вільний простір
        descriptionArea.setWrapText(true);

        g.add(new Label("Номер"), 0, 0);        g.add(numberField, 1, 0);
        g.add(new Label("Назва"), 0, 1);        g.add(nameField, 1, 1);
        g.add(new Label("Оператор"), 0, 2);     g.add(operatorField, 1, 2);
        g.add(new Label("PID"), 0, 3);          g.add(pid, 1, 3);
        g.add(descriptionLabel, 0, 4);          g.add(descriptionArea, 1, 4);
        return g;
    }

    // =====================================================================
    //  Показ і редагування
    // =====================================================================

    private void showProtocol(Protocol p) {
        if (p == null) {
            for (TextInputControl f : List.of(numberField, nameField, operatorField, pField, iField, dField, descriptionArea)) {
                f.clear();
            }
            stepsEditor.setSteps(List.of());
            return;
        }
        numberField.setText(String.valueOf(p.number()));
        nameField.setText(p.name());
        operatorField.setText(p.operator());
        pField.setText(Ui.num(p.pidP()));
        iField.setText(Ui.num(p.pidI()));
        dField.setText(Ui.num(p.pidD()));
        descriptionArea.setText(p.description());
        stepsEditor.setSteps(p.steps());
    }

    private void startNew() {
        originalNumber = null;
        showProtocol(null);                                    // усі поля порожні…
        Settings.Pid pid = state.defaultPid.get();             // …крім PID: там стандартні значення з налаштувань
        pField.setText(Ui.num(pid.p()));
        iField.setText(Ui.num(pid.i()));
        dField.setText(Ui.num(pid.d()));
        stepsEditor.setSteps(List.of(new Protocol.Step(0, 0, 0)));   // крок 0 є завжди
        editing.set(true);
        innerTabs.getSelectionModel().select(0);
        numberField.requestFocus();
    }

    /** «Створити протокол на основі…» (з вікна перегляду історії): нове редагування, поля заповнені з зразка. */
    public boolean startNewFrom(Protocol base) {
        if (editing.get()) {
            state.log.warn("Спочатку завершіть редагування протоколу у вкладці «Протоколи»");
            return false;
        }
        originalNumber = null;
        showProtocol(null);
        int free = state.protocols.stream().mapToInt(Protocol::number).max().orElse(0) + 1;
        numberField.setText(String.valueOf(free));            // вільний номер; можна змінити
        nameField.setText(base.name());
        operatorField.setText(base.operator());
        pField.setText(Ui.num(base.pidP()));
        iField.setText(Ui.num(base.pidI()));
        dField.setText(Ui.num(base.pidD()));
        descriptionArea.setText(base.description());
        stepsEditor.setSteps(base.steps());
        editing.set(true);
        innerTabs.getSelectionModel().select(0);
        nameField.requestFocus();
        return true;
    }

    private void startEdit() {
        Protocol selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        originalNumber = selected.number();
        editing.set(true);
        innerTabs.getSelectionModel().select(0);
        nameField.requestFocus();
    }

    private void cancel() {
        editing.set(false);
        showProtocol(table.getSelectionModel().getSelectedItem());
    }

    private void save() {
        Protocol p;
        try {
            p = readForm();
        } catch (IllegalArgumentException e) {
            state.log.error(e.getMessage());
            return;
        }
        String stepsError = Protocol.checkSteps(p.steps());
        if (stepsError != null) {
            state.log.error(stepsError);
            innerTabs.getSelectionModel().select(1);
            return;
        }

        // Змінили номер → це новий протокол (старий лишається). Номер зайнятий → замінюємо, але з підтвердженням.
        Protocol existing = state.protocols.stream().filter(x -> x.number() == p.number()).findFirst().orElse(null);
        boolean sameAsOriginal = originalNumber != null && originalNumber == p.number();
        if (existing != null && !sameAsOriginal
                && !Ui.confirm(state, "Номер зайнятий", "Протокол №" + p.number() + " вже існує. Замінити його?")) {
            return;
        }
        if (existing != null) state.protocols.set(state.protocols.indexOf(existing), p);
        else state.protocols.add(p);
        state.saveProtocols();

        editing.set(false);
        table.getSelectionModel().select(p);
        showProtocol(p);
        state.log.success("Протокол №" + p.number() + " «" + p.name() + "» збережено");
    }

    private Protocol readForm() {
        int number;
        try {
            number = Integer.parseInt(numberField.getText().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Номер протоколу має бути цілим числом");
        }
        if (number < 1) throw new IllegalArgumentException("Номер протоколу має бути не меншим за 1");
        String name = nameField.getText().trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Вкажіть назву протоколу");
        return new Protocol(number, name, operatorField.getText(), descriptionArea.getText(),
                readNumber(pField, "P"), readNumber(iField, "I"), readNumber(dField, "D"),
                stepsEditor.getSteps());
    }

    private double readNumber(TextField field, String name) {
        try {
            return Ui.parse(field.getText());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Коефіцієнт " + name + " має бути числом");
        }
    }

    private void deleteSelected() {
        Protocol selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) return;
        if (!Ui.confirm(state, "Видалення", "Видалити протокол №" + selected.number() + " «" + selected.name() + "»?")) return;
        state.protocols.remove(selected);
        state.saveProtocols();
        state.log.info("Протокол №" + selected.number() + " видалено");
    }
}
