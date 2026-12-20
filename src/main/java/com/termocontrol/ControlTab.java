package com.termocontrol;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * Вкладка «Керування»: кнопки, дані про поточне виконання, графік у реальному часі
 * та (поверх графіка) вікно зміни кроків під час виконання.
 * Уся логіка запуску живе в RunManager, тут лише показ і виклики.
 */
public class ControlTab extends Tab {

    private final AppState state;
    private final Device device;
    private final RunManager run;

    private final Button startBtn = new Button("▶ Старт");
    private final Button pauseBtn = new Button("⏸ Пауза");
    private final Button resumeBtn = new Button("⏯ Продовжити");
    private final Button stopBtn = new Button("⏹ Стоп");
    private final MenuButton paramsBtn = new MenuButton("Змінити параметри");

    private final Label protocolLabel = new Label();
    private final Label batchLabel = new Label();
    private final Label stepLabel = new Label();
    private final Label tempLabel = new Label();
    private final Label stateLabel = new Label();

    private final RunChart chart;

    private final StepsEditor stepsEditor;
    private final Label overlayTitle = new Label();
    private final Label overlayElapsed = new Label();
    private final VBox overlay = new VBox(10);

    public ControlTab(AppState state) {
        super("Керування");
        this.state = state;
        this.chart = new RunChart(state.showTolerance);
        this.device = state.device;
        this.run = state.run;
        this.stepsEditor = new StepsEditor(state.log);
        setClosable(false);

        // ---------- кнопки ----------
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, startBtn, pauseBtn, resumeBtn, stopBtn, spacer, paramsBtn);
        buttons.setAlignment(Pos.CENTER_LEFT);

        MenuItem pidItem = new MenuItem("Змінити PID регулятор…");
        MenuItem stepsItem = new MenuItem("Змінити протокол…");
        pidItem.setOnAction(e -> editPid());
        stepsItem.setOnAction(e -> openStepsOverlay());
        paramsBtn.getItems().addAll(pidItem, stepsItem);

        // Кнопки активні лише коли в пристрій успішно завантажено протокол
        startBtn.disableProperty().bind(Bindings.createBooleanBinding(
                () -> device.loaded().get() == null || !device.connected().get()
                        || device.runState().get() != Device.RunState.IDLE
                        || sensorFault(),
                device.loaded(), device.connected(), device.runState(), device.idleStatus()));
        pauseBtn.disableProperty().bind(Bindings.createBooleanBinding(
                () -> device.runState().get() != Device.RunState.RUNNING, device.runState()));
        resumeBtn.disableProperty().bind(Bindings.createBooleanBinding(
                () -> device.runState().get() != Device.RunState.PAUSED, device.runState()));
        stopBtn.disableProperty().bind(Bindings.createBooleanBinding(
                () -> device.runState().get() == Device.RunState.IDLE, device.runState()));
        paramsBtn.disableProperty().bind(device.loaded().isNull());

        startBtn.setOnAction(e -> run.start());
        pauseBtn.setOnAction(e -> run.pause());
        resumeBtn.setOnAction(e -> run.resume());
        stopBtn.setOnAction(e -> run.stop());

        // ---------- рядок стану ----------
        HBox info = new HBox(24, protocolLabel, batchLabel, stepLabel, tempLabel, stateLabel);
        info.setAlignment(Pos.CENTER_LEFT);
        protocolLabel.getStyleClass().add("info-strong");
        device.loaded().addListener((o, a, b) -> updateProtocolLabel());
        state.activeBatch.addListener((o, a, b) -> updateBatchLabel());
        device.runState().addListener((o, a, b) -> updateStateLabel());
        device.idleStatus().addListener((o, a, b) -> { updateStateLabel(); updateIdleReadout(); });
        resetReadout();
        updateProtocolLabel();
        updateBatchLabel();
        updateStateLabel();

        // ---------- підписка на дані запуску ----------
        run.addStartListener(() -> { chart.clear(); resetReadout(); });
        run.addSampleListener(this::onSample);
        run.addFinishListener(() -> {
            resetReadout();
            stepsEditor.currentStepProperty().set(-1);
            overlayElapsed.setText("");
        });

        StackPane chartPane = new StackPane(chart, buildOverlay());
        VBox.setVgrow(chartPane, Priority.ALWAYS);

        VBox root = new VBox(10, buttons, info, chartPane);
        root.setPadding(new Insets(10));
        setContent(root);
    }

    /** Новий знімок від пристрою (приходить регулярно, також на паузі). */
    private void onSample(Device.Telemetry t) {
        Protocol p = device.loaded().get();
        int total = p == null ? 0 : p.steps().size();
        stepLabel.setText("Крок: " + t.step() + " (усього " + total + ")" + (t.paused() ? ", пауза" : ""));
        tempLabel.setText("T: " + String.format("%.1f", t.temperature()) + " °C (задана " + String.format("%.1f", t.setpoint()) + ")");
        chart.add(t);
        if (overlay.isVisible()) refreshOverlayInfo(t);
    }

    // =====================================================================
    //  Вікно зміни кроків (поверх графіка)
    // =====================================================================

    private VBox buildOverlay() {
        overlayTitle.getStyleClass().add("info-strong");
        Label note = new Label("Виконані кроки заблоковані. Час поточного кроку — його ПОВНА тривалість: якщо його змінити, "
                + "крок розділиться на виконану частину і новий крок від поточного стану до нових параметрів "
                + "за час, що лишився. Наступні кроки можна змінювати, додавати й видаляти. "
                + "Збережений протокол у вкладці «Протоколи» не змінюється.");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);
        note.getStyleClass().add("hint");

        Button save = new Button("Зберегти зміни");
        Button cancel = new Button("Скасувати");
        save.setOnAction(e -> saveSteps());
        cancel.setOnAction(e -> overlay.setVisible(false));

        VBox.setVgrow(stepsEditor, Priority.ALWAYS);
        overlay.getChildren().addAll(overlayTitle, overlayElapsed, note, stepsEditor, new HBox(8, save, cancel));
        overlay.getStyleClass().add("overlay-card");
        overlay.setMaxSize(700, 500);
        overlay.setVisible(false);
        overlay.managedProperty().bind(overlay.visibleProperty());
        StackPane.setAlignment(overlay, Pos.CENTER);
        return overlay;
    }

    private void openStepsOverlay() {
        Protocol p = device.loaded().get();
        if (p == null) return;
        stepsEditor.setSteps(p.steps());
        stepsEditor.editableProperty().set(true);
        stepsEditor.currentStepProperty().set(run.currentStep());
        overlayTitle.setText("Кроки поточного виконання — протокол №" + p.number() + " «" + p.name() + "»");
        refreshOverlayInfo(run.last());
        overlay.setVisible(true);
    }

    /** Показує, скільки вже минуло в поточному кроці (потрібно для змін: від цього залежить поділ кроку). */
    private void refreshOverlayInfo(Device.Telemetry t) {
        Protocol p = device.loaded().get();
        stepsEditor.currentStepProperty().set(run.currentStep());
        if (t == null || p == null || !run.active() || t.step() >= p.steps().size()) {
            overlayElapsed.setText("Виконання не йде: усі кроки можна змінювати");
            return;
        }
        overlayElapsed.setText("Крок " + t.step() + ": минуло " + Ui.duration(Math.round(t.stepT()))
                + " із " + Ui.duration(p.steps().get(t.step()).timeSec()) + (t.paused() ? " (пауза)" : ""));
    }

    private void saveSteps() {
        String error = run.applyStepEdit(stepsEditor.getSteps(), () -> overlay.setVisible(false));
        if (error != null) state.log.error(error);
    }

    // =====================================================================
    //  PID
    // =====================================================================

    private void editPid() {
        Protocol p = device.loaded().get();
        if (p == null) return;
        PidDialog.show(state, "PID регулятор", "Протокол №" + p.number() + " «" + p.name() + "»",
                        new Settings.Pid(p.pidP(), p.pidI(), p.pidD()))
                .ifPresent(run::changePid);
    }

    // =====================================================================
    //  Підписи
    // =====================================================================

    private void resetReadout() {
        stepLabel.setText("Крок: —");
        tempLabel.setText("T: —");
    }

    private void updateProtocolLabel() {
        Protocol p = device.loaded().get();
        protocolLabel.setText(p == null ? "Протокол: не завантажено" : "Протокол: №" + p.number() + " — " + p.name());
    }

    private void updateBatchLabel() {
        int batch = state.activeBatch.get();
        batchLabel.setText("Batch: " + (batch == 0 ? "—" : "№" + batch));
    }

    private void updateStateLabel() {
        String text = switch (device.runState().get()) {
            case IDLE -> "зупинено";
            case RUNNING -> "працює";
            case PAUSED -> "пауза";
        };
        Device.IdleStatus idle = device.runState().get() == Device.RunState.IDLE ? device.idleStatus().get() : null;
        if (idle != null) {                                        // стан прошивки поза запуском (якщо вона його надсилає)
            text += switch (idle.state()) {
                case "IDLE" -> " — протокол завантажено, готовий до старту";
                case "INIT" -> " — протокол не завантажено";
                default -> "";
            };
        }
        stateLabel.setText("Стан: " + text);
    }

    /** Датчик температури не дає відліку (за рядками «S» поза запуском). Без таких рядків вважаємо, що все гаразд. */
    private boolean sensorFault() {
        Device.IdleStatus s = device.idleStatus().get();
        return s != null && !s.error().isEmpty();
    }

    /** Температура й стан датчика, поки запуску немає. Без даних (старий firmware) лишається «T: —». */
    private void updateIdleReadout() {
        if (device.runState().get() != Device.RunState.IDLE) return;
        Device.IdleStatus idle = device.idleStatus().get();
        if (idle == null) {
            tempLabel.setText("T: —");
        } else if (!idle.error().isEmpty()) {
            tempLabel.setText("T: — (" + Device.sensorText(idle.error()) + ")");
        } else if (Double.isNaN(idle.temperature())) {
            tempLabel.setText("T: —");
        } else {
            tempLabel.setText("T: " + String.format("%.1f", idle.temperature()) + " °C");
        }
    }
}
