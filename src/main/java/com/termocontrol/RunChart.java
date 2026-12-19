package com.termocontrol;

import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.Cursor;
import javafx.scene.Node;
import java.util.HashSet;
import java.util.Set;

/**
 * Графік запуску: виміряна й задана температура плюс «коридор» допуску.
 * Вісь часу — реальний час, тож пауза видна як горизонтальна «поличка» заданої температури.
 * Для довгих запусків точки автоматично проріджуються (на диску лишаються всі).
 */
public class RunChart extends LineChart<Number, Number> {

    private static final int MAX_POINTS = 3000;

    private final XYChart.Series<Number, Number> measured = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> setpoint = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> upper = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> lower = new XYChart.Series<>();
    private final NumberAxis yAxis;
    private int stride = 1;
    private final Set<XYChart.Series<Number, Number>> hidden = new HashSet<>();
    private int counter = 0;
    private double minY = Double.POSITIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;

    public RunChart() {
        super(new NumberAxis(), new NumberAxis());
        ((NumberAxis) getXAxis()).setLabel("Час, хв");
        yAxis = (NumberAxis) getYAxis();
        yAxis.setLabel("Температура, °C");
        yAxis.setAutoRanging(false);   // вісь рахуємо самі: коридор допуску не повинен розтягувати масштаб
        yAxis.setLowerBound(0);
        yAxis.setUpperBound(100);
        yAxis.setTickUnit(10);
        setAnimated(false);
        setCreateSymbols(false);
        measured.setName("Виміряна");
        setpoint.setName("Задана");
        upper.setName("Допуск ↑");
        lower.setName("Допуск ↓");
        getData().add(measured);
        getData().add(setpoint);
        getData().add(upper);
        getData().add(lower);
    }

    public void clear() {
        for (XYChart.Series<Number, Number> s : all()) s.getData().clear();
        stride = 1;
        counter = 0;
        minY = Double.POSITIVE_INFINITY;
        maxY = Double.NEGATIVE_INFINITY;
        updateRange();
    }

    /** Додає точку «наживо». */
    public void add(Device.Telemetry t) {
        if (counter++ % stride != 0) return;
        addPoint(t);
        if (measured.getData().size() > MAX_POINTS) thin();
        updateRange();
    }

    /** Показує готовий запис (з файлу), прорідивши його до розумної кількості точок. */
    public void setAll(List<Device.Telemetry> list) {
        clear();
        int step = Math.max(1, (int) Math.ceil(list.size() / (double) MAX_POINTS));
        for (int i = 0; i < list.size(); i += step) addPoint(list.get(i));
        int lastIndex = list.size() - 1;
        if (lastIndex >= 0 && lastIndex % step != 0) addPoint(list.get(lastIndex));   // кінець графіка — завжди
        updateRange();
    }

    private void addPoint(Device.Telemetry t) {
        double x = t.t() / 60.0;
        double allowed = Double.isNaN(t.allowedDeviation()) ? 0 : t.allowedDeviation();   // на кроці 0 допуску немає
        minY = Math.min(minY, Math.min(t.temperature(), t.setpoint()));
        maxY = Math.max(maxY, Math.max(t.temperature(), t.setpoint()));
        measured.getData().add(new XYChart.Data<>(x, t.temperature()));
        setpoint.getData().add(new XYChart.Data<>(x, t.setpoint()));
        upper.getData().add(new XYChart.Data<>(x, t.setpoint() + allowed));
        lower.getData().add(new XYChart.Data<>(x, t.setpoint() - allowed));
    }

    /** Масштаб осі Y — за виміряною та заданою температурою (з відступом і «круглими» поділками). */
    private void updateRange() {
        double lo = 0, hi = 100;
        if (minY <= maxY) {
            double pad = Math.max((maxY - minY) * 0.08, 2);
            lo = minY - pad;
            hi = maxY + pad;
        }
        double raw = (hi - lo) / 8;
        double magnitude = Math.pow(10, Math.floor(Math.log10(raw)));
        double unit = magnitude;
        for (double m : new double[]{1, 2, 5, 10}) {
            unit = m * magnitude;
            if (unit >= raw) break;
        }
        double lower = Math.floor(lo / unit) * unit;
        double upper = Math.ceil(hi / unit) * unit;
        if (yAxis.getLowerBound() != lower) yAxis.setLowerBound(lower);
        if (yAxis.getUpperBound() != upper) yAxis.setUpperBound(upper);
        if (yAxis.getTickUnit() != unit) yAxis.setTickUnit(unit);
    }

    /** Вдвічі проріджує всі лінії й подвоює крок — графік ніколи не стає надто важким. */
    private void thin() {
        for (XYChart.Series<Number, Number> s : all()) {
            List<XYChart.Data<Number, Number>> keep = new ArrayList<>();
            for (int i = 0; i < s.getData().size(); i += 2) keep.add(s.getData().get(i));
            s.getData().setAll(keep);
        }
        stride *= 2;
    }

    private List<XYChart.Series<Number, Number>> all() {
        return List.of(measured, setpoint, upper, lower);
    }

    // =====================================================================
    //  Показ/приховування ліній кліком по легенді
    // =====================================================================

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        hookLegend();
    }

    /** Елементи легенди йдуть у тому ж порядку, що й серії. Вішаємо обробник один раз на кожен елемент. */
    private void hookLegend() {
        List<XYChart.Series<Number, Number>> list = all();
        int i = 0;
        for (Node item : lookupAll(".chart-legend-item")) {
            if (i >= list.size()) break;
            XYChart.Series<Number, Number> s = list.get(i++);
            if (item.getProperties().putIfAbsent("legend-hook", Boolean.TRUE) == null) {
                item.setCursor(Cursor.HAND);
                item.setOnMouseClicked(e -> toggle(s));
            }
        }
        applyVisibility();
    }

    private void toggle(XYChart.Series<Number, Number> s) {
        List<XYChart.Series<Number, Number>> group = (s == upper || s == lower) ? List.of(upper, lower) : List.of(s);
        boolean show = hidden.contains(s);
        for (XYChart.Series<Number, Number> g : group) {
            if (show) hidden.remove(g); else hidden.add(g);
        }
        applyVisibility();
    }

    private void applyVisibility() {
        List<XYChart.Series<Number, Number>> list = all();
        for (XYChart.Series<Number, Number> s : list) {
            if (s.getNode() != null) s.getNode().setVisible(!hidden.contains(s));
        }
        int i = 0;
        for (Node item : lookupAll(".chart-legend-item")) {     // прихована лінія — «притьмарений» запис у легенді
            if (i >= list.size()) break;
            item.setOpacity(hidden.contains(list.get(i++)) ? 0.4 : 1.0);
        }
    }
}
