package com.termocontrol;


import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Вкладка «Керування»: кнопки Старт/Пауза/Продовжити/Стоп + графік у реальному часі. */
public class ControlTab extends Tab {

    private enum State { IDLE, RUNNING, PAUSED }

    private State state = State.IDLE;

    private final ComboBox<Protocol> protocolBox = new ComboBox<>();
    private final Button startBtn = new Button("▶ Старт");
    private final Button pauseBtn = new Button("⏸ Пауза");
    private final Button resumeBtn = new Button("⏯ Продовжити");
    private final Button stopBtn = new Button("⏹ Стоп");
    private final Label statusLabel = new Label();

    private final XYChart.Series<Number, Number> measuredSeries = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> setpointSeries = new XYChart.Series<>();

    // --- імітація даних; видали, коли підключиш справжній Arduino ---
    private double simTime = 0;
    private final Timeline simulation;

    public ControlTab(ObservableList<Protocol> protocols) {
        super("Керування");
        setClosable(false);

        // ---------- верхня панель керування ----------
        protocolBox.setItems(protocols);
        protocolBox.getSelectionModel().selectFirst();
        protocolBox.valueProperty().addListener((obs, o, n) -> updateButtons());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox controls = new HBox(8, new Label("Протокол:"), protocolBox,
                startBtn, pauseBtn, resumeBtn, stopBtn, spacer, statusLabel);
        controls.setAlignment(Pos.CENTER_LEFT);

        // ---------- графік ----------
        NumberAxis xAxis = new NumberAxis();
        xAxis.setLabel("Час, с");
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel("Температура, °C");
        yAxis.setForceZeroInRange(false);

        LineChart<Number, Number> chart = new LineChart<>(xAxis, yAxis);
        chart.setAnimated(false);       // без анімації — плавніше при частому оновленні
        chart.setCreateSymbols(false);  // без кружечків на кожній точці
        measuredSeries.setName("Виміряна");
        setpointSeries.setName("Задана");
        chart.getData().add(measuredSeries);
        chart.getData().add(setpointSeries);
        VBox.setVgrow(chart, Priority.ALWAYS);

        VBox root = new VBox(10, controls, chart);
        root.setPadding(new Insets(10));
        setContent(root);

        // ---------- імітація: точка кожні 0.5 с ----------
        simulation = new Timeline(new KeyFrame(Duration.millis(500), e -> {
            simTime += 0.5;
            double setpoint = currentSetpoint();
            double measured = 20 + (setpoint - 20) * (1 - Math.exp(-simTime / 60)) + (Math.random() - 0.5);
            addPoint(simTime, measured, setpoint);
        }));
        simulation.setCycleCount(Animation.INDEFINITE);

        // ---------- кнопки ----------
        startBtn.setOnAction(e -> {
            // TODO: надіслати в Arduino команду старту з параметрами протоколу
            measuredSeries.getData().clear();
            setpointSeries.getData().clear();
            simTime = 0;
            simulation.play();
            setState(State.RUNNING);
        });
        pauseBtn.setOnAction(e -> {
            // TODO: команда паузи в Arduino
            simulation.pause();
            setState(State.PAUSED);
        });
        resumeBtn.setOnAction(e -> {
            // TODO: команда продовження в Arduino
            simulation.play();
            setState(State.RUNNING);
        });
        stopBtn.setOnAction(e -> {
            // TODO: команда зупинки в Arduino
            simulation.stop();
            setState(State.IDLE);
        });

        updateButtons();
    }

    /**
     * Головний метод для графіка: додає одну точку.
     * Можна викликати з будь-якого потоку (наприклад, з потоку, що читає COM-порт).
     */
    public void addPoint(double timeSec, double measuredTemp, double setpointTemp) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> addPoint(timeSec, measuredTemp, setpointTemp));
            return;
        }
        measuredSeries.getData().add(new XYChart.Data<>(timeSec, measuredTemp));
        setpointSeries.getData().add(new XYChart.Data<>(timeSec, setpointTemp));
    }

    private double currentSetpoint() {
        Protocol p = protocolBox.getValue();
        if (p != null && !p.getSteps().isEmpty()) {
            return p.getSteps().get(0).targetTempProperty().get();
        }
        return 80;
    }

    private void setState(State newState) {
        state = newState;
        updateButtons();
    }

    private void updateButtons() {
        startBtn.setDisable(state != State.IDLE || protocolBox.getValue() == null);
        pauseBtn.setDisable(state != State.RUNNING);
        resumeBtn.setDisable(state != State.PAUSED);
        stopBtn.setDisable(state == State.IDLE);
        protocolBox.setDisable(state != State.IDLE); // не міняти протокол під час роботи
        statusLabel.setText("Стан: " + switch (state) {
            case IDLE -> "зупинено";
            case RUNNING -> "працює";
            case PAUSED -> "пауза";
        });
    }
}

