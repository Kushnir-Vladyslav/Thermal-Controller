package com.termocontrol;

/** Вміст файлу налаштувань. Нові параметри просто додавай сюди як поля. */
public record Settings(Theme theme, Pid defaultPid, Boolean showTolerance) {

    public enum Theme { LIGHT, DARK }

    /** Коефіцієнти PID-регулятора. */
    public record Pid(double p, double i, double d) {}

    public Settings {
        // якщо в файлі якогось поля немає — підставляється значення за замовчуванням
        if (theme == null) theme = Theme.LIGHT;
        if (defaultPid == null) defaultPid = new Pid(0, 0, 0);
        if (showTolerance == null) showTolerance = true;
    }

    public static Settings defaults() {
        return new Settings(Theme.LIGHT, new Pid(0, 0, 0), true);
    }
}
