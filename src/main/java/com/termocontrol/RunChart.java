package com.termocontrol;

import javafx.beans.property.BooleanProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.Cursor;
import javafx.scene.Node;
import java.util.HashSet;
import java.util.Set;
import javafx.util.StringConverter;

/**
 * Графік запуску: виміряна й задана температура плюс «коридор» допуску.
 * Вісь часу — реальний час, тож пауза видна як горизонтальна «поличка» заданої температури.
 * Для довгих запусків точки автоматично проріджуються (на диску лишаються всі).
 */
public class RunChart extends LineChart<Number, Number> {

    private static final int MAX_POINTS = 3000;

    private static final double MIN_SPAN = 60;                    // мінімальний діапазон осі часу, с
    private static final double[] TIME_UNITS =                    // «круглі» кроки поділок, с
            {5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 14400, 28800, 43200, 86400};

    private final NumberAxis xAxis;
    private double maxX = 0;

    private final XYChart.Series<Number, Number> measured = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> setpoint = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> upper = new XYChart.Series<>();
    private final XYChart.Series<Number, Number> lower = new XYChart.Series<>();
    private final NumberAxis yAxis;
    private final BooleanProperty showTolerance;
    private final ChangeListener<Boolean> toleranceListener = (o, a, b) -> applyVisibility();

    private int stride = 1;
    private final Set<XYChart.Series<Number, Number>> hidden = new HashSet<>();
    private int counter = 0;
    private double minY = Double.POSITIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;

    public RunChart(BooleanProperty showTolerance) {
        super(new NumberAxis(), new NumberAxis());
        this.showTolerance = showTolerance;
        xAxis = (NumberAxis) getXAxis();
        xAxis.setLabel("Час");
        xAxis.setAutoRanging(false);                // вісь рахуємо самі: «круглі» поділки й мінімальний діапазон
        xAxis.setLowerBound(0);
        xAxis.setUpperBound(MIN_SPAN);
        xAxis.setTickUnit(10);
        xAxis.setMinorTickVisible(false);
        xAxis.setTickLabelFormatter(new StringConverter<>() {
            @Override public String toString(Number n) { return formatTime(n.doubleValue()); }
            @Override public Number fromString(String s) { return 0; }
        });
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
        showTolerance.addListener(new WeakChangeListener<>(toleranceListener)); // weak: вікна історії не мають текти
    }

    private boolean isHidden(XYChart.Series<Number, Number> s) {
        if (s == upper || s == lower) return !showTolerance.get();
        return hidden.contains(s);
    }

    public void clear() {
        for (XYChart.Series<Number, Number> s : all()) s.getData().clear();
        stride = 1;
        counter = 0;
        maxX = 0;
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
        double x = t.t();                                          // секунди; підписи осі форматує formatTime
        maxX = Math.max(maxX, x);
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

        // Вісь часу: від 0 до «круглого» значення, не менше MIN_SPAN, не більше ~8 поділок
        double span = Math.max(MIN_SPAN, maxX);
        double xUnit = TIME_UNITS[TIME_UNITS.length - 1];
        for (double u : TIME_UNITS) {
            xUnit = u;
            if (span / u <= 8) break;
        }
        double xMax = Math.ceil(span / xUnit) * xUnit;
        if (xAxis.getUpperBound() != xMax) xAxis.setUpperBound(xMax);
        if (xAxis.getTickUnit() != xUnit) xAxis.setTickUnit(xUnit);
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

    /** 55 → «0:55», 400 → «6:40», 5400 → «1:30:00». */
    private static String formatTime(double seconds) {
        long s = Math.round(seconds);
        if (s >= 3600) return String.format("%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
        return String.format("%d:%02d", s / 60, s % 60);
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
        if (s == upper || s == lower) {          // межі — через спільний прапорець
            showTolerance.set(!showTolerance.get());
            return;                              // applyVisibility викличе слухач
        }
        if (!hidden.remove(s)) hidden.add(s);
        applyVisibility();
    }

    private void applyVisibility() {
        List<XYChart.Series<Number, Number>> list = all();
        for (XYChart.Series<Number, Number> s : list) {
            if (s.getNode() != null) s.getNode().setVisible(!isHidden(s));
        }
        int i = 0;
        for (Node item : lookupAll(".chart-legend-item")) {     // прихована лінія — «притьмарений» запис у легенді
            if (i >= list.size()) break;
            item.setOpacity(isHidden(list.get(i++)) ? 0.4 : 1.0);
        }
    }
}
