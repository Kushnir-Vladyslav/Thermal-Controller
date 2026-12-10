package com.termocontrol;

import java.util.List;

/**
 * Протокол нагріву. Незмінний (record): тому протокол, завантажений у пристрій,
 * ніколи не «зачепить» той, що лежить у списку протоколів, і навпаки.
 */
public record Protocol(int number, String name, String operator, String description,
                       double pidP, double pidI, double pidD, List<Step> steps) {

    /**
     * target       — температура, °C
     * timeSec      — крок 0: максимальний час очікування; інші кроки: за скільки секунд досягти target
     * maxDeviation — допустиме відхилення, °C (після нього аварійне відключення); для кроку 0 не використовується
     */
    public record Step(double target, long timeSec, double maxDeviation) {
        public Step withTarget(double v) { return new Step(v, timeSec, maxDeviation); }
        public Step withTime(long v) { return new Step(target, v, maxDeviation); }
        public Step withDeviation(double v) { return new Step(target, timeSec, v); }
    }

    public Protocol {
        name = name == null ? "" : name.trim();
        operator = operator == null ? "" : operator.trim();
        description = description == null ? "" : description;
        // крок 0 існує завжди
        steps = (steps == null || steps.isEmpty()) ? List.of(new Step(0, 0, 0)) : List.copyOf(steps);
    }

    public Protocol withSteps(List<Step> newSteps) {
        return new Protocol(number, name, operator, description, pidP, pidI, pidD, newSteps);
    }

    public Protocol withPid(double p, double i, double d) {
        return new Protocol(number, name, operator, description, p, i, d, steps);
    }

    /** Перевірка кроків перед збереженням. Повертає текст помилки або null, якщо все гаразд. */
    public static String checkSteps(List<Step> steps) {
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            if (s.timeSec() <= 0) return "Крок " + i + ": час має бути більшим за 00:00:00";
            if (i > 0 && s.maxDeviation() <= 0) return "Крок " + i + ": вкажіть максимальне відхилення (більше 0)";
        }
        return null;
    }
}
