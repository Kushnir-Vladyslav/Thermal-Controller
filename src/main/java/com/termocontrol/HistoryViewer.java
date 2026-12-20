package com.termocontrol;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.VPos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Вікно перегляду одного запуску: «Опис», «Кроки», «Графік», «Події» та кнопки дій.
 * Дані читаються з папки data/batches/batch-NNNN/.
 */
public class HistoryViewer {

    private final AppState state;
    private final HistoryEntry entry;
    private final Path dir;
    private final Stage stage = new Stage();
    private final RunChart chart;
    private final TabPane tabs = new TabPane();
    private final Tab chartTab = new Tab("Графік");

    private Protocol protocol;                       // кінцевий протокол запуску (може не збігатися з жодним збереженим)
    private List<Device.Telemetry> samples = List.of();
    private List<RunRecorder.Event> events = List.of();

    public static void show(AppState state, HistoryEntry entry) {
        if (entry == null) return;
        new HistoryViewer(state, entry).stage.show();
    }

    private HistoryViewer(AppState state, HistoryEntry entry) {
        this.state = state;
        this.chart = new RunChart(state.showTolerance);
        this.entry = entry;
        this.dir = RunRecorder.dir(state.storage.dir(), entry.batch());
        load();

        Tab infoTab = new Tab("Опис", buildInfo());
        StepsEditor stepsEditor = new StepsEditor(state.log);   // за замовчуванням лише для перегляду
        stepsEditor.setSteps(protocol == null ? List.of() : protocol.steps());
        stepsEditor.setPadding(new Insets(12));
        Tab stepsTab = new Tab("Кроки", stepsEditor);
        chart.setAll(samples);
        chartTab.setContent(chart);
        Tab eventsTab = new Tab("Події", buildEvents());
        for (Tab t : List.of(infoTab, stepsTab, chartTab, eventsTab)) t.setClosable(false);
        tabs.getTabs().addAll(infoTab, stepsTab, chartTab, eventsTab);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        VBox root = new VBox(10, tabs, buildButtons());
        root.setPadding(new Insets(10));
        Scene scene = new Scene(root, 1000, 660);
        state.bindTheme(scene);

        stage.initOwner(state.owner);
        stage.setTitle("Batch №" + entry.batch() + " — " + entry.protocolName());
        stage.setScene(scene);
        stage.setMinWidth(760);
        stage.setMinHeight(480);
    }

    private void load() {
        try { protocol = state.storage.read(dir.resolve("protocol.json"), Protocol.class); }
        catch (IOException e) { protocol = null; }
        try { samples = RunRecorder.readSamples(dir.resolve("samples.csv")); }
        catch (IOException e) { samples = List.of(); }
        try { events = RunRecorder.readEvents(dir.resolve("events.csv")); }
        catch (IOException e) { events = List.of(); }
        if (samples.isEmpty()) state.log.warn("Для batch №" + entry.batch() + " немає даних графіка");
    }

    // =====================================================================
    //  Вкладки
    // =====================================================================

    private GridPane buildInfo() {
        GridPane g = new GridPane();
        g.setHgap(10);
        g.setVgap(8);
        g.setPadding(new Insets(12));
        ColumnConstraints labels = new ColumnConstraints();
        labels.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        ColumnConstraints values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        g.getColumnConstraints().addAll(labels, values);

        Protocol p = protocol;
        int row = 0;
        row = addRow(g, row, "Batch №", String.valueOf(entry.batch()));
        row = addRow(g, row, "Протокол", "№" + entry.protocolNumber() + " «" + entry.protocolName() + "»");
        row = addRow(g, row, "Оператор", p == null ? "—" : p.operator());
        row = addRow(g, row, "Початок", entry.startedAt());
        row = addRow(g, row, "Тривалість", Ui.duration(entry.durationSec()));
        row = addRow(g, row, "Статус", entry.status());
        row = addRow(g, row, "PID (кінцевий)", p == null ? "—"
                : "P=" + Ui.num(p.pidP()) + "  I=" + Ui.num(p.pidI()) + "  D=" + Ui.num(p.pidD()));

        TextArea runNote = new TextArea(entry.description());   // опис запуску можна редагувати
        runNote.setWrapText(true);
        runNote.setPrefRowCount(3);
        runNote.focusedProperty().addListener((o, was, now) -> { if (!now) saveRunNote(runNote.getText()); });
        stage.setOnHiding(e -> saveRunNote(runNote.getText()));
        TextArea protoNote = readOnlyArea(p == null ? "" : p.description());
        Label l1 = new Label("Опис запуску");
        Label l2 = new Label("Опис протоколу");
        GridPane.setValignment(l1, VPos.TOP);
        GridPane.setValignment(l2, VPos.TOP);
        GridPane.setVgrow(runNote, Priority.ALWAYS);
        GridPane.setVgrow(protoNote, Priority.ALWAYS);
        g.add(l1, 0, row);       g.add(runNote, 1, row++);
        g.add(l2, 0, row);       g.add(protoNote, 1, row);
        return g;
    }

    private int addRow(GridPane g, int row, String label, String value) {
        Label v = new Label(value);
        v.setWrapText(true);
        g.add(new Label(label), 0, row);
        g.add(v, 1, row);
        return row + 1;
    }

    /** Запис в історії незмінний, тож шукаємо його за номером batch і замінюємо копією з новим описом. */
    private void saveRunNote(String text) {
        for (int i = 0; i < state.history.size(); i++) {
            HistoryEntry e = state.history.get(i);
            if (e.batch() != entry.batch()) continue;
            if (!e.description().equals(text)) {
                state.history.set(i, e.withDescription(text));
                state.saveHistory();
            }
            return;
        }
    }

    private TextArea readOnlyArea(String text) {
        TextArea a = new TextArea(text);
        a.setEditable(false);
        a.setWrapText(true);
        a.setPrefRowCount(3);
        return a;
    }

    private TableView<RunRecorder.Event> buildEvents() {
        TableView<RunRecorder.Event> table = new TableView<>(FXCollections.observableArrayList(events));
        table.setPlaceholder(new Label("Подій немає"));
        table.getColumns().add(eventColumn("Час", 100, e -> Ui.duration(Math.round(e.t()))));
        table.getColumns().add(eventColumn("Подія", 160, RunRecorder.Event::type));
        TableColumn<RunRecorder.Event, String> details = eventColumn("Деталі", 600, RunRecorder.Event::text);
        details.prefWidthProperty().bind(table.widthProperty().subtract(100 + 160 + 22));   // «Деталі» займають решту ширини
        table.getColumns().add(details);
        return table;
    }

    private TableColumn<RunRecorder.Event, String> eventColumn(String title, double width,
                                                              java.util.function.Function<RunRecorder.Event, String> getter) {
        TableColumn<RunRecorder.Event, String> col = new TableColumn<>(title);
        col.setPrefWidth(width);
        col.setSortable(false);
        col.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(getter.apply(cd.getValue())));
        return col;
    }

    // =====================================================================
    //  Кнопки
    // =====================================================================

    private FlowPane buildButtons() {
        Button basedOn = new Button("Створити протокол на основі цього");
        Button toDevice = new Button("Завантажити в пристрій");
        Button exportCsv = new Button("Експорт даних (CSV)");
        Button exportPng = new Button("Експорт графіка (PNG)");

        basedOn.setOnAction(e -> state.newProtocolFrom.accept(protocol));
        toDevice.setOnAction(e -> state.device.uploadProtocol(protocol));
        exportCsv.setOnAction(e -> chooseAndRun("Експорт даних", "batch-" + String.format("%04d", entry.batch()) + ".csv",
                "Файли CSV", "*.csv", this::exportCsv));
        exportPng.setOnAction(e -> {
            tabs.getSelectionModel().select(chartTab);   // графік має бути видимий, щоб його «сфотографувати»
            chooseAndRun("Експорт графіка", "batch-" + String.format("%04d", entry.batch()) + ".png",
                    "Зображення PNG", "*.png", this::exportPng);
        });

        basedOn.setDisable(protocol == null);
        exportCsv.setDisable(samples.isEmpty());
        exportPng.setDisable(samples.isEmpty());
        // у пристрій — лише коли він підключений і нічого не виконується
        toDevice.disableProperty().bind(Bindings.createBooleanBinding(
                () -> protocol == null || !state.device.connected().get() || state.device.uploading().get()
                        || state.device.runState().get() != Device.RunState.IDLE,
                state.device.connected(), state.device.uploading(), state.device.runState()));

        return new FlowPane(8, 8, basedOn, toDevice, exportCsv, exportPng);
    }

    private interface IoAction { void run(Path file) throws IOException; }

    private void chooseAndRun(String title, String fileName, String filterName, String pattern, IoAction action) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.setInitialFileName(fileName);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(filterName, pattern));
        File file = chooser.showSaveDialog(stage);
        if (file == null) return;
        // для PNG потрібен один «кадр» на оновлення вікна: дочекаємось, поки вкладка «Графік» відобразиться
        Platform.runLater(() -> {
            try {
                action.run(file.toPath());
                state.log.success("Збережено: " + file.getName());
            } catch (IOException ex) {
                state.log.error("Не вдалося зберегти " + file.getName() + ": " + ex.getMessage());
            }
        });
    }

    void exportCsv(Path target) throws IOException {
        Files.copy(dir.resolve("samples.csv"), target, StandardCopyOption.REPLACE_EXISTING);
    }

    void exportPng(Path target) throws IOException {
        Ui.savePng(chart, target);
    }
}
