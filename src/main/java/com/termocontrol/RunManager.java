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

        device.loaded().addListener((o, was, now) -> {
            if (active() && now != null) {
                runProtocol = now;
                recorder.saveProtocol(now);
            }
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
        device.start(() -> beginRun(p), () -> { });   // текст помилки вже в журналі від Device
    }

    /** Викликається, коли контролер підтвердив START: лише тепер з'являється batch, запис в історії й файли. */
    private void beginRun(Protocol p) {
        int batch = state.nextBatch();
        state.history.add(new HistoryEntry(batch, p.number(), p.name(), LocalDateTime.now().format(DATE_TIME), 0, HistoryEntry.RUNNING, ""));
        state.saveHistory();   // номер batch зберігаємо одразу, щоб він не повторився
        state.activeBatch.set(batch);

        runProtocol = p;
        last = null;
        recorder = new RunRecorder(state.storage, batch, p, state.log);
        recorder.event(0, "Старт", "Протокол №" + p.number() + " «" + p.name() + "»");
        startListeners.forEach(Runnable::run);
        state.log.info("Batch №" + batch + ": запуск протоколу №" + p.number() + " «" + p.name() + "»");
    }

    // Усе, що фіксується в історії й журналі, робимо лише після «OK» від контролера.

    public void pause() {
        if (!active()) return;
        device.pause(() -> {
            if (!active()) return;
            pauseStartedAt = lastT();
            recorder.event(lastT(), "Пауза", "");
            state.log.info("Batch №" + state.activeBatch.get() + ": пауза");
        });
    }

    public void resume() {
        if (!active()) return;
        device.resume(() -> {
            if (!active()) return;
            recorder.event(lastT(), "Продовження", "Пауза тривала " + Ui.duration(Math.round(lastT() - pauseStartedAt)));
            state.log.info("Batch №" + state.activeBatch.get() + ": виконання продовжено");
        });
    }

    public void stop() {
        if (!active()) return;
        device.stop(() -> finish("Зупинено вручну", "", AppLog.Level.WARN));   // finish сам перевіряє, чи запуск ще йде
    }

    public void changePid(Settings.Pid pid) {
        device.updatePid(pid.p(), pid.i(), pid.d());
        if (active()) {
            recorder.event(lastT(), "Зміна PID", "P=" + Ui.num(pid.p()) + ", I=" + Ui.num(pid.i()) + ", D=" + Ui.num(pid.d()));
        }
    }

    /**
     * Застосовує змінені кроки. Якщо змінено поточний крок, надсилаємо його «як є», а за ним новий крок
     * із повним часом; поділ робить контролер. Повертає текст помилки або null (надсилання почалось);
     * onApplied викликається, коли контролер підтвердив зміну.
     */
    public String applyStepEdit(List<Protocol.Step> edited, Runnable onApplied) {
        Protocol loaded = device.loaded().get();
        if (loaded == null) return "Протокол не завантажено";
        String error = Protocol.checkSteps(edited);
        if (error != null) return error;

        List<Protocol.Step> original = loaded.steps();
        List<Protocol.Step> toSend = edited;
        int current = currentStep();
        int split = -1;

        if (current >= 0) {
            if (edited.size() <= current || !edited.subList(0, current).equals(original.subList(0, current))) {
                return "Виконані кроки змінювати, а поточний видаляти не можна. Зміни не збережено";
            }
            Protocol.Step before = original.get(current);
            Protocol.Step after = edited.get(current);
            if (current >= 1 && !after.equals(before)) {
                long done = Math.round(last == null ? 0 : last.stepT());   // орієнтовно; остаточно перевіряє контролер
                if (after.timeSec() <= done) {
                    return "Час поточного кроку (повна тривалість) має бути більшим за вже витрачений: " + Ui.duration(done);
                }
                split = current;
                toSend = new ArrayList<>(edited.subList(0, current));
                toSend.add(before);   // поточний крок як є
                toSend.add(after);    // новий: повний час, нові параметри
                toSend.addAll(edited.subList(current + 1, edited.size()));
            }
        }

        final int splitStep = split;
        boolean started = device.updateSteps(toSend, splitStep, applied -> {
            String note = "Кроки змінено";
            if (splitStep >= 0) {
                Protocol.Step head = applied.get(splitStep), tail = applied.get(splitStep + 1);
                note = "Крок " + splitStep + " розділено: виконана частина (" + Ui.duration(head.timeSec()) + " до "
                        + Ui.num(head.target()) + " °C) і новий крок " + (splitStep + 1) + " (" + Ui.duration(tail.timeSec())
                        + " до " + Ui.num(tail.target()) + " °C)";
                // не чекаємо наступного знімка: повторна правка одразу бачить уже новий поточний крок
                if (active() && last != null) last = last.afterStepEdit(splitStep + 1, 0, tail.maxDeviation());
            }
            if (active()) recorder.event(lastT(), "Зміна кроків", note);
            state.log.success(note);
            onApplied.run();
        }, () -> { });   // текст помилки вже в журналі від Device
        return started ? null : "Попередня зміна кроків ще надсилається";
    }

    // =====================================================================
    //  Дані від пристрою
    // =====================================================================

    private void onTelemetry(Device.Telemetry raw) {
        if (!active()) return;
        Device.Telemetry t = raw.phase() == Device.Phase.RUNNING ? raw : repairFinalSample(raw);
        if (t != null) {
            last = t;
            recorder.sample(t);
            sampleListeners.forEach(l -> l.accept(t));
        }
        if (raw.phase() == Device.Phase.FINISHED) finish("Завершено", "", AppLog.Level.SUCCESS);
        else if (raw.phase() == Device.Phase.ALARM) finish("Аварія", raw.message(), AppLog.Level.ERROR);
    }

    /**
     * В останньому знімку контролер обнуляє «задану» (DONE) і, при несправності датчика, «виміряну» температуру.
     * Це не виміри, тож підставляємо останні справжні значення. Повертає null, якщо підставити нема чого
     * (аварія на першому ж знімку): такий знімок не пишемо, а причина лишається в подіях.
     */
    private Device.Telemetry repairFinalSample(Device.Telemetry t) {
        boolean badSetpoint = t.phase() == Device.Phase.FINISHED && t.setpoint() == 0;
        boolean badTemperature = t.temperature() == 0;
        if (!badSetpoint && !badTemperature) return t;
        if (last == null) return null;
        return new Device.Telemetry(t.t(), t.protocolT(), t.stepT(), t.step(),
                badSetpoint ? last.setpoint() : t.setpoint(),
                badTemperature ? last.temperature() : t.temperature(),
                t.allowedDeviation(), t.paused(), t.phase(), t.message());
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
