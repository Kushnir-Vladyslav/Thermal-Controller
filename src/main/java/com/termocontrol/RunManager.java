package com.termocontrol;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Керує запуском: видає batch, пише історію й дані на диск, обробляє паузу та зміни «на льоту».
 * Живе окремо від інтерфейсу: запис іде, навіть якщо вкладка «Керування» не відкрита.
 * Вкладка лише підписується на знімки (addSampleListener) і показує їх.
 */
public class RunManager {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AppState state;
    private final Device device;
    private RunRecorder recorder;
    private Protocol runProtocol;          // протокол саме цього запуску (з усіма змінами)
    private Device.Telemetry last;
    private double pauseStartedAt;

    private final List<Consumer<Device.Telemetry>> sampleListeners = new ArrayList<>();
    private final List<Runnable> startListeners = new ArrayList<>();
    private final List<Runnable> finishListeners = new ArrayList<>();

    public RunManager(AppState state) {
        this.state = state;
        this.device = state.device;
        device.addTelemetryListener(this::onTelemetry);
        // пристрій відвалився посеред виконання
        device.connected().addListener((o, was, now) -> {
            if (!now && active()) finish("Зв'язок втрачено", "", AppLog.Level.ERROR);
        });
    }

    public boolean active() { return state.activeBatch.get() != 0; }

    /** Номер кроку, що виконується (-1, якщо запуску немає). */
    public int currentStep() { return active() && last != null ? last.step() : -1; }

    public Device.Telemetry last() { return last; }

    public void addSampleListener(Consumer<Device.Telemetry> l) { sampleListeners.add(l); }
    public void addStartListener(Runnable l) { startListeners.add(l); }
    public void addFinishListener(Runnable l) { finishListeners.add(l); }

    private double lastT() { return last == null ? 0 : last.t(); }

    // =====================================================================
    //  Керування
    // =====================================================================

    public void start() {
        Protocol p = device.loaded().get();
        if (p == null || active()) return;
        int batch = state.nextBatch();
        state.history.add(new HistoryEntry(batch, p.number(), p.name(), LocalDateTime.now().format(DATE_TIME), 0, "Виконується", ""));
        state.saveHistory();   // номер batch зберігаємо одразу, щоб він не повторився
        state.activeBatch.set(batch);

        runProtocol = p;
        last = null;
        recorder = new RunRecorder(state.storage, batch, p, state.log);
        recorder.event(0, "Старт", "Протокол №" + p.number() + " «" + p.name() + "»");
        startListeners.forEach(Runnable::run);
        device.start();
        state.log.info("Batch №" + batch + ": запуск протоколу №" + p.number() + " «" + p.name() + "»");
    }

    public void pause() {
        if (!active()) return;
        device.pause();
        pauseStartedAt = lastT();
        recorder.event(lastT(), "Пауза", "");
        state.log.info("Batch №" + state.activeBatch.get() + ": пауза");
    }

    public void resume() {
        if (!active()) return;
        device.resume();
        recorder.event(lastT(), "Продовження", "Пауза тривала " + Ui.duration(Math.round(lastT() - pauseStartedAt)));
        state.log.info("Batch №" + state.activeBatch.get() + ": виконання продовжено");
    }

    public void stop() {
        if (!active()) return;
        device.stop();
        finish("Зупинено вручну", "", AppLog.Level.WARN);
    }

    public void changePid(Settings.Pid pid) {
        device.updatePid(pid.p(), pid.i(), pid.d());
        if (active()) {
            runProtocol = device.loaded().get();
            recorder.event(lastT(), "Зміна PID", "P=" + Ui.num(pid.p()) + ", I=" + Ui.num(pid.i()) + ", D=" + Ui.num(pid.d()));
            recorder.saveProtocol(runProtocol);
        }
    }

    /**
     * Застосовує змінені кроки. Поточний крок при зміні ділиться на дві частини:
     *  - виконана частина закінчується в момент збереження (її час і температура — те, що вже відбулося);
     *  - новий крок починається з цього стану й іде до нових параметрів за час, що лишився
     *    (повна тривалість кроку, задана в редакторі, мінус уже витрачений час).
     * Повертає текст помилки або null.
     */
    public String applyStepEdit(List<Protocol.Step> edited) {
        Protocol loaded = device.loaded().get();
        if (loaded == null) return "Протокол не завантажено";
        String error = Protocol.checkSteps(edited);
        if (error != null) return error;

        List<Protocol.Step> original = loaded.steps();
        List<Protocol.Step> result = edited;
        int current = currentStep();
        int newCurrent = current;
        double elapsed = last == null ? 0 : last.stepT();
        String note = "Кроки змінено";

        if (current >= 0) {
            if (edited.size() <= current || !edited.subList(0, current).equals(original.subList(0, current))) {
                return "Виконані кроки змінювати, а поточний видаляти не можна. Зміни не збережено";
            }
            Protocol.Step before = original.get(current);
            Protocol.Step after = edited.get(current);
            long done = Math.round(elapsed);
            if (current >= 1 && !after.equals(before) && done > 0) {
                if (after.timeSec() <= done) {
                    return "Час поточного кроку (повна тривалість) має бути більшим за вже витрачений: " + Ui.duration(done);
                }
                Protocol.Step head = new Protocol.Step(Math.round(last.setpoint() * 100) / 100.0, done, before.maxDeviation());
                Protocol.Step tail = new Protocol.Step(after.target(), after.timeSec() - done, after.maxDeviation());
                result = new ArrayList<>(edited.subList(0, current));
                result.add(head);
                result.add(tail);
                result.addAll(edited.subList(current + 1, edited.size()));
                newCurrent = current + 1;
                elapsed = 0;
                note = "Крок " + current + " розділено: виконана частина (" + Ui.duration(head.timeSec()) + " до "
                        + Ui.num(head.target()) + " °C) і новий крок " + newCurrent + " (" + Ui.duration(tail.timeSec())
                        + " до " + Ui.num(tail.target()) + " °C)";
            }
        }

        device.updateSteps(result, newCurrent, elapsed);
        runProtocol = device.loaded().get();
        if (active() && last != null && newCurrent >= 0 && newCurrent < result.size()) {
            // не чекаємо наступного знімка: повторна правка одразу бачить уже новий поточний крок
            last = last.afterStepEdit(newCurrent, elapsed, newCurrent >= 1 ? result.get(newCurrent).maxDeviation() : Double.NaN);
        }
        if (active()) {
            recorder.event(lastT(), "Зміна кроків", note);
            recorder.saveProtocol(runProtocol);
        }
        state.log.success(note);
        return null;
    }

    // =====================================================================
    //  Дані від пристрою
    // =====================================================================

    private void onTelemetry(Device.Telemetry t) {
        if (!active()) return;
        last = t;
        recorder.sample(t);
        sampleListeners.forEach(l -> l.accept(t));
        if (t.phase() == Device.Phase.FINISHED) finish("Завершено", "", AppLog.Level.SUCCESS);
        else if (t.phase() == Device.Phase.ALARM) finish("Аварія", t.message(), AppLog.Level.ERROR);
    }

    /** Закриває запуск: дописує подію, зберігає кінцевий протокол, оновлює запис в історії. */
    private void finish(String status, String message, AppLog.Level level) {
        int batch = state.activeBatch.get();
        if (batch == 0) return;
        recorder.event(lastT(), status, message);
        recorder.saveProtocol(runProtocol);
        recorder.close();

        long seconds = Math.round(lastT());   // реальна тривалість, разом із паузами
        for (int i = 0; i < state.history.size(); i++) {
            HistoryEntry e = state.history.get(i);
            if (e.batch() == batch) {
                state.history.set(i, e.withResult(seconds, status));
                break;
            }
        }
        state.saveHistory();
        state.activeBatch.set(0);
        state.log.log(level, "Batch №" + batch + ": " + status.toLowerCase() + (message.isEmpty() ? "" : " — " + message));
        finishListeners.forEach(Runnable::run);
    }
}
