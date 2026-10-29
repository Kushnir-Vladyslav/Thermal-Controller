package com.termocontrol;


import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/** Протокол = назва + список кроків (цільова температура, швидкість нагріву, витримка). */
public class Protocol {

    public static class Step {
        private final DoubleProperty targetTemp = new SimpleDoubleProperty();
        private final DoubleProperty rampRate = new SimpleDoubleProperty();
        private final DoubleProperty holdMinutes = new SimpleDoubleProperty();

        public Step(double targetTemp, double rampRate, double holdMinutes) {
            this.targetTemp.set(targetTemp);
            this.rampRate.set(rampRate);
            this.holdMinutes.set(holdMinutes);
        }

        public DoubleProperty targetTempProperty() { return targetTemp; }
        public DoubleProperty rampRateProperty() { return rampRate; }
        public DoubleProperty holdMinutesProperty() { return holdMinutes; }
    }

    private final StringProperty name = new SimpleStringProperty();
    private final ObservableList<Step> steps = FXCollections.observableArrayList();

    public Protocol(String name) {
        this.name.set(name);
    }

    public StringProperty nameProperty() { return name; }
    public String getName() { return name.get(); }
    public ObservableList<Step> getSteps() { return steps; }

    /** ListView і ComboBox показують саме цей текст. */
    @Override
    public String toString() { return getName(); }
}
