package com.termocontrol;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.util.Duration;

import com.fazecast.jSerialComm.SerialPort;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Зв'язок із контролером по COM-порту (Arduino).
 *
 * Решта програми спілкується з пристроєм ТІЛЬКИ через цей клас.
 *
 * Потоки:
 *   потік JavaFX   — усі властивості, слухачі, черга очікуваних відповідей (waiting), watchdog;
 *   device-io      — один потік для всього повільного й для запису в порт (відкрити, закрити, рукостискання, write);
 *   device-reader  — читає порт і складає рядки; сам нічого не змінює, а передає рядок у потік JavaFX;
 *   port-scanner   — раз на 2 с питає систему про список портів.
 *
 * Протокол: текстові рядки ASCII, кінець рядка «\n». Дробові числа — з крапкою.
 *   програма → контролер            контролер → програма
 *   HELLO                           HELLO <версія прошивки>
 *   PROTO n P I D k  + k × STEP     OK | ERR <код>   (одна відповідь на всю команду, після останнього STEP)
 *   STEP i цільова секунди допуск
 *   UPDATE k крок секунд + k × STEP OK | ERR <код>
 *   PID P I D                       OK | ERR <код>
 *   START | PAUSE | RESUME | STOP   OK | ERR <код>
 *   (знімок стану — сам, раз на секунду, поки виконується протокол, у тому числі на паузі)
 *   T t protocolT stepT крок задана виміряна допуск|- paused(0/1) RUN|DONE|ALARM [код]
 *   «допуск» на кроці 0 — мінус «-». Коди аварій: DEV, TIMEOUT, SENSOR.
 *   Останній знімок запуску (DONE чи ALARM) — з номером кроку, на якому все закінчилось; після нього знімки припиняються.
 *   Помилки: BAD_STEP, BUSY, NO_PROTO, UNKNOWN (список — у errorText).
 */
public class Device {

    public enum RunState { IDLE, RUNNING, PAUSED }
    public enum Phase { RUNNING, FINISHED, ALARM }

    /** Один пункт меню підключення. id — те, що знадобиться для відкриття порту (наприклад, «COM3»). */
    public record Option(String id, String title) {}

    /**
     * Знімок стану, який регулярно надсилає контролер.
     *  t                — час пристрою від старту, с. Іде ЗАВЖДИ, також на паузі;
     *  protocolT        — час за протоколом, с. На паузі стоїть;
     *  stepT            — скільки секунд триває поточний крок. На паузі стоїть;
     *  allowedDeviation — допуск поточного кроку; NaN для кроку 0 (там допуску немає).
     */
    public record Telemetry(double t, double protocolT, double stepT, int step, double setpoint, double temperature,
                            double allowedDeviation, boolean paused, Phase phase, String message) {
        public double deviation() { return temperature - setpoint; }

        /** Знімок після зміни кроків: той самий стан, але вже з новим поточним кроком. */
        Telemetry afterStepEdit(int newStep, double newStepT, double newAllowed) {
            return new Telemetry(t, protocolT, newStepT, newStep, setpoint, temperature, newAllowed, paused, phase, message);
        }

        Telemetry withStep(int newStep) {
            return new Telemetry(t, protocolT, stepT, newStep, setpoint, temperature, allowedDeviation, paused, phase, message);
        }
    }

    /**
     * Стан пристрою поза запуском (рядок «S»). state — «INIT» (протоколу немає) або «IDLE» (протокол завантажено);
     * temperature — NaN, якщо датчик не дає відліку; error — код помилки датчика або порожньо.
     */
    public record IdleStatus(String state, double temperature, String error) {}

    /** Команда, що чекає відповіді «OK» / «ERR». Відповіді приходять у тому ж порядку, в якому надсилались команди. */
    private record Reply(String what, Runnable onOk, Runnable onErr) {}

    private final AppLog log;
    private final List<Consumer<Telemetry>> telemetryListeners = new ArrayList<>();

    private final ReadOnlyObjectWrapper<IdleStatus> idleStatus = new ReadOnlyObjectWrapper<>();   // null — даних немає

    // ---------- підключення ----------
    /** Знайдені пристрої. Список наповнює і оновлює сканер (startScanning), а меню на нього «підписане». */
    private final ObservableList<Option> options = FXCollections.observableArrayList();
    private final ReadOnlyBooleanWrapper connected = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyBooleanWrapper connecting = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyObjectWrapper<Option> current = new ReadOnlyObjectWrapper<>();

    // ---------- протокол у пристрої та стан виконання ----------
    private final ReadOnlyObjectWrapper<Protocol> loaded = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyBooleanWrapper uploading = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyObjectWrapper<RunState> runState = new ReadOnlyObjectWrapper<>(RunState.IDLE);

    // ---------- пошук пристроїв ----------
    private static final boolean AUTO_CONNECT_ON_START = true;   // при запуску шукати потрібний пристрій серед усіх портів
    private static final int AUTO_ATTEMPTS = 2;                  // скільки разів пробуємо кожен порт під час автопошуку
    private static final int AUTO_HELLO_TRIES = 4;               // HELLO за одну спробу: 4 × 500 мс = 2 с
    private static final long SCAN_PERIOD_MS = 2000;             // як часто питати систему про список портів
    private ScheduledExecutorService scanner;
    private boolean firstScan = true;
    private boolean scanErrorShown;

    // ---------- порт ----------
    private static final int BAUD = 115200;                      // має збігатись із Serial.begin(115200) у прошивці
    private static final int HELLO_TRIES = 8;                    // Arduino Uno/Nano перезавантажується при відкритті порту
    private static final int HELLO_WAIT_MS = 500;                // й перші 1–2 с не відповідає: тому кілька спроб
    private static final long SILENCE_LIMIT_NANOS = 5_000_000_000L;   // скільки чекаємо відповіді, перш ніж вважати зв'язок втраченим
    private static final int MAX_LINE = 200;                     // захист від потоку сміття без кінця рядка

    private static final int IDLE_BAD_LIMIT = 3;                 // скільки поспіль поганих відліків датчика показуємо як помилку
    private static final long IDLE_STALE_NANOS = 4_000_000_000L;  // стільки без рядка «S» — і показ гасне


    /** Поточний порт. Пишеться з потоку JavaFX, читається з усіх — тому volatile. null = порту немає. */
    private volatile SerialPort port;
    /** Порт, з якого потік-читач вийшов (порт зник). Потрібен, щоб не пропустити обрив, що стався між рукостисканням і «Підключено». */
    private volatile SerialPort deadPort;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "device-io");
        t.setDaemon(true);
        return t;
    });
    private volatile CompletableFuture<String> hello;            // відповідь на HELLO: заповнює потік-читач, чекає device-io
    private final Deque<Reply> waiting = new ArrayDeque<>();     // тільки потік JavaFX
    private final Timeline watchdog = new Timeline(new KeyFrame(Duration.seconds(1), e -> checkSilence()));
    private long lastRx;                                         // коли востаннє щось приходило (System.nanoTime)
    private boolean starting;                                    // «START» надіслано, відповіді ще немає
    private Telemetry lastTelemetry;

    private long idleRx;                                         // коли востаннє приходив рядок «S»
    private int idleBadStreak;                                   // скільки поганих відліків датчика підряд

    private boolean updatingSteps;                               // триває процес завантаження протоколу
    private boolean stateCommandPending;                         // «PAUSE»/«RESUME» надіслано, відповіді ще немає
    private boolean stopping;                                    // «STOP» надіслано, відповіді ще немає
    /** Автопошук скасовано (користувач сам вибрав порт) або він уже завершився. Читається з device-io. */
    private volatile boolean autoCancelled;

    public Device(AppLog log) {
        this.log = log;
        watchdog.setCycleCount(Animation.INDEFINITE);
        runState.addListener((o, a, b) -> { if (b != RunState.IDLE) idleStatus.set(null); });
    }

    public ObservableList<Option> options()                 { return options; }
    public ReadOnlyBooleanProperty connected()              { return connected.getReadOnlyProperty(); }
    public ReadOnlyBooleanProperty connecting()             { return connecting.getReadOnlyProperty(); }
    public ReadOnlyObjectProperty<Option> current()         { return current.getReadOnlyProperty(); }
    public ReadOnlyObjectProperty<Protocol> loaded()        { return loaded.getReadOnlyProperty(); }
    public ReadOnlyBooleanProperty uploading()              { return uploading.getReadOnlyProperty(); }
    public ReadOnlyObjectProperty<RunState> runState()      { return runState.getReadOnlyProperty(); }
    public ReadOnlyObjectProperty<IdleStatus> idleStatus()  { return idleStatus.getReadOnlyProperty(); }

    /** Підписка на знімки стану. Слухачі викликаються в потоці JavaFX (з потоку порту — через Platform.runLater). */
    public void addTelemetryListener(Consumer<Telemetry> listener) { telemetryListeners.add(listener); }

    private void emit(Telemetry t) { telemetryListeners.forEach(l -> l.accept(t)); }

    // =====================================================================
    //  Пошук пристроїв («сигнал ззовні»)
    // =====================================================================

    /** Запускає фонове опитування списку портів. Викликати один раз після показу вікна. */
    public void startScanning() {
        if (scanner != null) return;
        scanner = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "port-scanner");
            t.setDaemon(true);   // не заважає закриттю програми
            return t;
        });
        scanner.scheduleWithFixedDelay(() -> {
            try {
                List<Option> found = scanPorts();                 // фоновий потік
                Platform.runLater(() -> applyScan(found));        // зміни списку — тільки в потоці JavaFX
            } catch (RuntimeException e) {
                if (!scanErrorShown) {                            // не засипаємо повідомленнями кожні 2 с
                    scanErrorShown = true;
                    Platform.runLater(() -> log.error("Помилка пошуку пристроїв: " + e.getMessage()));
                }
            }
        }, 0, SCAN_PERIOD_MS, TimeUnit.MILLISECONDS);
    }

    public void stopScanning() {
        if (scanner != null) scanner.shutdownNow();
    }

    /** Запит до системи: які пристрої підключені зараз. */
    private List<Option> scanPorts() {
        List<Option> list = new ArrayList<>();
        for (SerialPort p : SerialPort.getCommPorts())
            list.add(new Option(p.getSystemPortName(), p.getSystemPortName() + " — " + p.getDescriptivePortName()));
        return list;
    }

    /** Звіряє знайдене зі списком options: додає нові, прибирає зниклі — решту не чіпає, щоб меню не «блимало». */
    private void applyScan(List<Option> found) {
        boolean quiet = firstScan;   // під час першого сканування не повідомляємо про кожен пристрій

        for (Option old : List.copyOf(options)) {
            if (found.stream().noneMatch(f -> f.id().equals(old.id()))) {
                options.remove(old);
                boolean isCurrent = connected.get() && current.get() != null && current.get().id().equals(old.id());
                if (!quiet && !isCurrent) log.info("Зник пристрій: " + old.title());
            }
        }
        for (int i = 0; i < found.size(); i++) {
            Option f = found.get(i);
            if (options.stream().noneMatch(o -> o.id().equals(f.id()))) {
                options.add(Math.min(i, options.size()), f);
                if (!quiet) log.info("З'явився пристрій: " + f.title());
            }
        }

        // Підключений пристрій зник зі списку — його витягнули
        Option cur = current.get();
        if (connected.get() && cur != null && found.stream().noneMatch(f -> f.id().equals(cur.id()))) {
            connectionLost();
        }

        if (firstScan) {
            firstScan = false;
            if (AUTO_CONNECT_ON_START) {
                if (options.isEmpty()) log.warn("Автопідключення: пристроїв не знайдено");
                else autoConnect(List.copyOf(options));
            }
        }
    }

    /**
     * Зв'язок обірвався не з нашої волі: витягнули кабель (бачить сканер або потік-читач) чи контролер
     * замовк (бачить watchdog). Усі три шляхи сходяться тут.
     */
    private void connectionLost() {
        if (!connected.get()) return;
        Option lost = current.get();
        dropConnection();
        log.error("Зв'язок із пристроєм втрачено" + (lost == null ? "" : ": " + lost.title()));
    }

    /** Усе, що треба зробити, коли порт більше не потрібен (і при звичайному відключенні, і при втраті зв'язку). */
    private void dropConnection() {
        watchdog.stop();
        SerialPort p = port;
        port = null;                       // потік-читач бачить це й виходить із циклу
        if (p != null) io.execute(p::closePort);   // закриття може «спати» — не в потоці JavaFX
        waiting.clear();                   // відповіді, що вже не прийдуть
        starting = false;
        updatingSteps = false;
        stateCommandPending = false;
        stopping = false;
        uploading.set(false);
        runState.set(RunState.IDLE);
        connected.set(false);
        current.set(null);
        loaded.set(null);                  // після відключення пристрій «забуває» протокол
        idleStatus.set(null);
        idleBadStreak = 0;
    }

    // =====================================================================
    //  Підключення
    // =====================================================================

    public void connect(Option option) {
        if (connecting.get()) return;
        if (runState.get() != RunState.IDLE) {
            log.warn("Під час виконання змінювати підключення не можна");
            return;
        }
        autoCancelled = true;                                     // ручний вибір важливіший за автопошук
        if (connected.get()) disconnect();
        connecting.set(true);
        log.info("Підключення до " + option.title() + "…");

        io.execute(() -> {                                        // фоновий потік: тут можна чекати
            try {
                Opened opened = openAndHandshake(option, HELLO_TRIES);
                Platform.runLater(() -> finishConnect(option, opened, false));   // результат — в потік JavaFX
            } catch (Exception e) {
                String why = e.getMessage() == null ? e.toString() : e.getMessage();
                Platform.runLater(() -> {
                    connecting.set(false);
                    log.error("Не вдалося підключитися до " + option.title() + ": " + why);
                });
            }
        });
    }

    /** Відкритий порт, що відповів на HELLO, і текст привітання прошивки. */
    private record Opened(SerialPort port, String firmware) {}

    /**
     * Потік device-io. Відкриває порт і чекає на HELLO. Якщо не вийшло — порт закрито, кидає виняток.
     * Спільна частина ручного підключення й автопошуку.
     */
    private Opened openAndHandshake(Option option, int helloTries) throws Exception {
        SerialPort p = SerialPort.getCommPort(option.id());
        try {
            p.setComPortParameters(BAUD, 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
            p.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, 200, 0);
            if (!p.openPort()) throw new IOException("порт не відкрився (зайнятий іншою програмою?)");

            CompletableFuture<String> answer = new CompletableFuture<>();
            hello = answer;
            port = p;
            startReader(p);
            String firmware = null;
            for (int i = 0; i < helloTries && firmware == null; i++) {
                write(p, "HELLO");
                try { firmware = answer.get(HELLO_WAIT_MS, TimeUnit.MILLISECONDS); }
                catch (TimeoutException e) { /* ще раз */ }
            }
            if (firmware == null) throw new IOException("контролер не відповідає на контрольний запит");
            return new Opened(p, firmware);
        } catch (Exception e) {
            if (port == p) port = null;
            p.closePort();
            throw e;
        }
    }

    /** Потік JavaFX: порт відповів — оголошуємо підключення. */
    private void finishConnect(Option option, Opened opened, boolean auto) {
        connecting.set(false);
        if (port != opened.port()) return;                        // за цей час щось змінилось (наприклад, порт зник)
        current.set(option);
        connected.set(true);
        lastRx = System.nanoTime();
        watchdog.play();
        String fw = opened.firmware().substring(5).trim();
        log.success((auto ? "Автопідключення: знайдено пристрій " : "Підключено: ") + option.title() + " (" + fw + ")");
        if (deadPort == opened.port()) connectionLost();          // порт зник уже після рукостискання
    }

    /** Закриває порт, який нікому не потрібен (автопошук знайшов пристрій, але користувач уже вибрав інший). */
    private void discard(SerialPort p) {
        if (port == p) port = null;
        io.execute(p::closePort);
    }

    // ---------- автопошук: по AUTO_ATTEMPTS спроб на кожен порт, мовчки; підсумок — одним повідомленням ----------

    private void autoConnect(List<Option> candidates) {
        log.info("Автопідключення: пошук пристрою (портів: " + candidates.size() + ")…");
        autoProbe(candidates, 0, 1);
    }

    private void autoProbe(List<Option> list, int index, int attempt) {
        if (index >= list.size()) {
            Platform.runLater(() -> { if (!autoCancelled) log.warn("Автопідключення: потрібний пристрій не знайдено"); });
            return;
        }
        Option option = list.get(index);
        io.execute(() -> {
            if (autoCancelled) return;
            Opened opened;
            try {
                opened = openAndHandshake(option, AUTO_HELLO_TRIES);
            } catch (Exception e) {
                if (attempt < AUTO_ATTEMPTS) autoProbe(list, index, attempt + 1);
                else autoProbe(list, index + 1, 1);
                return;
            }
            if (autoCancelled) { discard(opened.port()); return; }
            Platform.runLater(() -> {
                if (autoCancelled || connecting.get() || connected.get()) { discard(opened.port()); return; }
                autoCancelled = true;                              // знайшли — автопошук завершено
                finishConnect(option, opened, true);
            });
        });
    }

    public void disconnect() {
        if (!connected.get()) return;
        if (runState.get() != RunState.IDLE) {
            log.warn("Спочатку зупиніть виконання");
            return;
        }
        dropConnection();
        log.info("Відключено");
    }

    // =====================================================================
    //  Читання й запис
    // =====================================================================

    /** Потік-читач: складає байти в рядки. Сам нічого в Device не міняє — тільки передає рядок далі. */
    private void startReader(SerialPort p) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[256];
            StringBuilder line = new StringBuilder();
            while (p == port) {
                int n = p.readBytes(buf, buf.length);              // чекає до 200 мс (див. таймаути)
                if (n < 0) break;                                  // порт зник
                for (int i = 0; i < n; i++) {
                    char c = (char) (buf[i] & 0xFF);               // байт у Java знаковий — без маски були б від'ємні значення
                    if (c == '\n') {
                        String s = line.toString().trim();         // trim прибирає «\r» від println
                        line.setLength(0);
                        if (!s.isEmpty()) onLineFromPort(p, s);
                    } else if (line.length() < MAX_LINE) {
                        line.append(c);
                    }
                }
            }
            if (p == port) {
                deadPort = p;
                Platform.runLater(() -> { if (p == port) connectionLost(); });
            }
        }, "device-reader");
        t.setDaemon(true);
        t.start();
    }

    /** Викликається з потоку-читача. */
    private void onLineFromPort(SerialPort p, String line) {
        if (p != port) return;                                     // рядок із застарілого з'єднання
        if (line.startsWith("HELLO")) {                            // рукостискання обробляє device-io, у JavaFX воно не потрібне
            CompletableFuture<String> h = hello;
            if (h != null) h.complete(line);
            return;
        }
        Platform.runLater(() -> { if (p == port && connected.get()) handleLine(line); });   // до «Підключено» чужий потік сміття ігноруємо
    }

    /** Запис у порт. Викликати лише з потоку device-io (це гарантує порядок рядків і не блокує JavaFX). */
    private static void write(SerialPort p, String line) {
        byte[] data = (line + "\n").getBytes(StandardCharsets.US_ASCII);
        p.writeBytes(data, data.length);
    }

    /**
     * Надсилає команду й запам'ятовує, що робити, коли контролер відповість. Стан (loaded, runState…) міняється
     * не тут, а в onOk: тільки після того, як контролер підтвердив.
     */
    private void command(String what, String line, Runnable onOk, Runnable onErr) {
        SerialPort p = port;
        if (!connected.get() || p == null) { log.error("Пристрій не підключено"); onErr.run(); return; }
        if (waiting.isEmpty()) lastRx = System.nanoTime();         // «годинник мовчання» іде від моменту, коли почали чекати
        waiting.add(new Reply(what, onOk, onErr));
        io.execute(() ->  write(p, line));
    }

    /** Надсилає рядки по одному: наступний — лише після «OK» на попередній. При «ERR» решта не надсилається. */
    private void sendSequence(String what, List<String> lines, int index, Runnable onDone, Runnable onFail) {
        if (index >= lines.size()) { onDone.run(); return; }
        String label = lines.size() > 1 ? what + " (" + (index + 1) + "/" + lines.size() + ")" : what;
        command(label, lines.get(index),
                () -> sendSequence(what, lines, index + 1, onDone, onFail),
                onFail);
    }

    /**
     * Повторює поділ, який зробив контролер. Беремо останній знімок, що прийшов ДО «OK»:
     * контролер ділить крок раніше, ніж друкує наступний знімок, тож знімок ще «до поділу».
     * Похибка — до секунди, і це лише запис у копії протоколу.
     */
    private List<Protocol.Step> mirror(List<Protocol.Step> steps, int currentStep) {
        if (currentStep < 0) return steps;
        Telemetry t = lastTelemetry;
        if (t == null || t.step() != currentStep || Double.isNaN(t.stepT())) {
            log.warn("Немає свіжого знімка для запису поділу кроку: час і температура виконаної частини в копії протоколу не уточнені");
            return steps;   // нумерація кроків усе одно збігається з пристроєм
        }
        long done = Math.max(1, Math.round(t.stepT()));
        List<Protocol.Step> out = new ArrayList<>(steps);
        Protocol.Step head = out.get(currentStep), tail = out.get(currentStep + 1);
        out.set(currentStep, new Protocol.Step(Math.round(t.setpoint() * 100) / 100.0, done, head.maxDeviation()));
        out.set(currentStep + 1, tail.withTime(Math.max(1, tail.timeSec() - done)));
        lastTelemetry = t.afterStepEdit(currentStep + 1, 0, tail.maxDeviation());   // щоб швидка повторна правка бачила вже новий крок
        return out;
    }

    // =====================================================================
    //  Обробка рядків від контролера (потік JavaFX)
    // =====================================================================

    private void handleLine(String line) {
        lastRx = System.nanoTime();
        try {
            if (line.equals("OK")) {
                Reply r = waiting.poll();
                if (r != null) r.onOk().run();
            } else if (line.startsWith("ERR")) {
                Reply r = waiting.poll();
                String code = line.substring(3).trim();
                log.error((r == null ? "Контролер" : "«" + r.what() + "»") + ": " + errorText(code));
                if (r != null) r.onErr().run();
            } else if (line.startsWith("T ")) {
                onTelemetry(parseTelemetry(line));
            } else if (line.startsWith("S ")) {
                onIdleStatus(line);
            } else {
                log.warn("Контролер: " + line);                    // наприклад, привітання завантажувача
            }
        } catch (RuntimeException e) {                             // зіпсований рядок не повинен валити програму
            log.warn("Не вдалося розібрати рядок від контролера: «" + line + "» (" + e + ")");
        }
    }

    /** T t protocolT stepT крок задана виміряна допуск|- paused(0/1) RUN|DONE|ALARM [код] */
    private Telemetry parseTelemetry(String line) {
        String[] f = line.trim().split("\\s+");
        if (f.length < 10) throw new IllegalArgumentException("очікувалось щонайменше 10 полів, є " + f.length);
        int step = Integer.parseInt(f[4]);
        Phase phase = switch (f[9]) {
            case "RUN" -> Phase.RUNNING;
            case "DONE" -> Phase.FINISHED;
            case "ALARM" -> Phase.ALARM;
            default -> throw new IllegalArgumentException("невідома фаза " + f[9]);
        };
        String message = phase == Phase.ALARM ? alarmText(f.length > 10 ? f[10] : "", step) : "";
        return new Telemetry(Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]), step,
                Double.parseDouble(f[5]), Double.parseDouble(f[6]),
                f[7].equals("-") ? Double.NaN : Double.parseDouble(f[7]),      // «-» — допуску немає (крок 0)
                f[8].equals("1"), phase, message);
    }

    private void onTelemetry(Telemetry t) {
        lastTelemetry = t;
        boolean ended = t.phase() != Phase.RUNNING;
        if (ended) {
            runState.set(RunState.IDLE);                           // DONE або ALARM: спершу стан, потім знімок
        } else if (runState.get() != RunState.IDLE) {
            runState.set(t.paused() ? RunState.PAUSED : RunState.RUNNING);   // контролер — джерело істини про паузу
        }
        emit(t);
        if (ended) {
            loaded.set(null);                                      // контролер після завершення очищає протокол
            log.info("Контролер очистив протокол: для нового запуску завантажте його знову");
        }
    }

    /**
     * S INIT|IDLE температура|- код|-   Лише для показу, ніде не зберігається й ні на що не впливає.
     * Поодинокі погані відліки датчика (він іноді «блимає») не показуємо: помилка з'являється,
     * коли вона тримається IDLE_BAD_LIMIT рядків (≈ стільки ж секунд) поспіль.
     */
    private void onIdleStatus(String line) {
        if (runState.get() != RunState.IDLE) return;               // запізнілий рядок із часів до старту
        String[] f = line.trim().split("\\s+");
        if (f.length < 4) throw new IllegalArgumentException("очікувалось 4 поля, є " + f.length);
        double temp = f[2].equals("-") ? Double.NaN : Double.parseDouble(f[2]);
        String error = f[3].equals("-") ? "" : f[3];
        idleRx = System.nanoTime();
        if (error.isEmpty()) {
            idleBadStreak = 0;
        } else if (++idleBadStreak < IDLE_BAD_LIMIT) {
            IdleStatus prev = idleStatus.get();                    // «блимання»: тримаємо попередню температуру
            error = "";
            temp = prev == null ? Double.NaN : prev.temperature();
        }
        idleStatus.set(new IdleStatus(f[1], temp, error));
    }

    /** Текст аварії для людини. Контролер надсилає лише код; числа беремо з протоколу, який ми в нього завантажили. */
    private String alarmText(String code, int step) {
        Protocol p = loaded.get();
        Protocol.Step s = (p != null && step >= 0 && step < p.steps().size()) ? p.steps().get(step) : null;
        return switch (code) {
            case "DEV" -> "Крок " + step + ": відхилення температури перевищило "
                    + (s == null ? "допуск" : Ui.num(s.maxDeviation()) + " °C");
            case "TIMEOUT" -> s == null ? "Крок 0: задану температуру не досягнуто за відведений час"
                    : "Крок 0: температуру " + Ui.num(s.target()) + " °C не досягнуто за " + Ui.duration(s.timeSec());
            case "PRC" -> "Обрив: термопара не підключена";
            case "SCGRN" -> "Коротке замикання на GND термодатчика";
            case "SCVCC" -> "Коротке замикання на VCC термодатчика";
            case "NEGT" -> "Негативна температура";
            case "SENSOR" -> "Несправність датчика температури";
            case "UNTOUCH" -> "Нагрів не фіксується: термопара не виставлена або несправність реле";
            case "NOCHIP" -> "Немає зв'язку з модулем MAX31855 (перевірте SPI, живлення, CS)";
            default -> "Аварія контролера" + (code.isEmpty() ? "" : " (" + code + ")");
        };
    }

    private static String errorText(String code) {
        return switch (code) {
            case "BAD_STEP" -> "некоректний крок";
            case "Not_INIT_PROT" -> "спроба завантажити протокол без ініціалізації";
            case "LOST_STEP" -> "підчас завантаження протокол відбулась втрата кроку";
            case "DOUBLE_INIT_STEP" -> "підчас завантаження протоколу надіслано один крок двічі";
            case "STEP_CHANGED" -> "при оновлені протоколу змінений крок завершився";
            case "BAD_CHANG_TIME" -> "новий час для поточного кроку менший за час який він вже виконується";
            case "BUSY" -> "контролер зайнятий (виконується протокол?)";
            case "NO_PROTO" -> "протокол не завантажено";
            case "BAD_STATE" -> "некоректна команда зміни статусу";
            case "BAD_PARSE" -> "некоректні параметри команди";
            case "BAD_PID" -> "некоректні значення PID";
            case "BAD_INIT" -> "не вдала спроба створити новий протокол";
            case "UNKNOWN" -> "невідома команда";
            case "BUF_OVERFLOW" -> "команда довша ніж може вмістити буфер";
            case "EMPTY_COM" -> "команда не містить жодного символу";
            case "NO_SENSOR" -> "датчик температури не дає коректних показів — запуск не розпочато";
            default -> code.isEmpty() ? "відмова" : code;
        };
    }

    public static String sensorText(String code) {
        return switch (code) {
            case "PRC" -> "Обрив: термопара не підключена";
            case "SCGRN" -> "Коротке замикання на GND термодатчика";
            case "SCVCC" -> "Коротке замикання на VCC термодатчика";
            case "NOCHIP" -> "Немає зв'язку з модулем MAX31855 (перевірте SPI, живлення, CS)";
            default -> "Несправність датчика температури";
        };
    }

    /** Раз на секунду: чекаємо відповідь або знімки стану, а контролер мовчить довше за ліміт — зв'язок втрачено. */
    private void checkSilence() {
        if (idleStatus.get() != null && System.nanoTime() - idleRx > IDLE_STALE_NANOS) idleStatus.set(null);
        boolean expectingSomething = !waiting.isEmpty() || runState.get() != RunState.IDLE;   // на паузі знімки теж ідуть
        if (expectingSomething && System.nanoTime() - lastRx > SILENCE_LIMIT_NANOS) {
            log.error("Контролер не відповідає понад " + SILENCE_LIMIT_NANOS / 1_000_000_000L + " с");
            connectionLost();
        }
    }

    // =====================================================================
    //  Протокол
    // =====================================================================

    private static List<String> stepLines(List<Protocol.Step> steps) {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Protocol.Step s = steps.get(i);
            lines.add("STEP " + i + " " + Ui.num(s.target()) + " " + s.timeSec() + " " + Ui.num(s.maxDeviation()));
        }
        return lines;
    }

    /** Завантаження протоколу в пристрій. Відбувається асинхронно; результат — у журналі та в loaded(). */
    public void uploadProtocol(Protocol protocol) {
        if (!connected.get()) {
            log.error("Пристрій не підключено");
            return;
        }
        if (runState.get() != RunState.IDLE) {
            log.warn("Під час виконання завантажити протокол не можна");
            return;
        }
        if (runState.get() != RunState.IDLE || starting) { log.warn("Під час виконання завантажити протокол не можна"); return; }
        if (uploading.get()) return;

        uploading.set(true);
        loaded.set(null);
        log.info("Завантаження протоколу №" + protocol.number() + " у контролер…");

        List<String> lines = new ArrayList<>();
        lines.add("PROTO " + Ui.num(protocol.pidP()) + " " + Ui.num(protocol.pidI()) + " "
                + Ui.num(protocol.pidD()) + " " + protocol.steps().size());
        lines.addAll(stepLines(protocol.steps()));

        sendSequence("Завантаження протоколу", lines, 0,
                () -> {
                    uploading.set(false);
                    loaded.set(protocol);
                    log.success("Протокол №" + protocol.number() + " «" + protocol.name() + "» завантажено");
                },
                () -> uploading.set(false));
    }

    public void updatePid(double p, double i, double d) {
        if (loaded.get() == null) { log.error("Спочатку завантажте протокол"); return; }
        command("Зміна PID", "PID " + Ui.num(p) + " " + Ui.num(i) + " " + Ui.num(d),
                () -> {
                    loaded.set(loaded.get().withPid(p, i, d));
                    log.success("PID оновлено: P=" + Ui.num(p) + ", I=" + Ui.num(i) + ", D=" + Ui.num(d));
                },
                () -> {});
    }

    /**
     * toSend — список для надсилання. Якщо splitStep ≥ 0: на місці splitStep стоїть поточний крок «як є»,
     * на splitStep+1 — новий крок із ПОВНИМ часом. Поділ робить контролер, а ми повторюємо його в копії протоколу.
     * Повертає false, якщо надсилання не почалось.
     */
    public boolean updateSteps(List<Protocol.Step> steps, int currentStep,
                               Consumer<List<Protocol.Step>> onApplied, Runnable onFailed) {
        if (loaded.get() == null) { log.error("Спочатку завантажте протокол"); return false; }
        if (updatingSteps) { log.warn("Попередня зміна кроків ще надсилається"); return false; }
        updatingSteps = true;

        List<String> lines = new ArrayList<>();
        lines.add("UPDATE " + steps.size() + " " + currentStep);
        lines.addAll(stepLines(steps));

        sendSequence("Зміна кроків", lines, 0,
                () -> {
                    updatingSteps = false;
                    List<Protocol.Step> applied = mirror(steps, currentStep);
                    loaded.set(loaded.get().withSteps(applied));
                    onApplied.accept(applied);
                },
                () -> { updatingSteps = false; onFailed.run(); });
        return true;
    }

    // =====================================================================
    //  Керування виконанням
    // =====================================================================

    public void start(Runnable onStarted, Runnable onFailed) {
        if (loaded.get() == null || runState.get() != RunState.IDLE || starting) return;
        starting = true;     // до відповіді runState ще IDLE — без прапорця швидкий другий клік надіслав би друге START
        command("Старт", "START",
                () -> { starting = false; runState.set(RunState.RUNNING); onStarted.run(); },
                () -> { starting = false; onFailed.run(); });
    }

    /**
     * Пауза: заморожується лише хід протоколу. Вимірювання, регулятор і контроль допуску працюють далі.
     * onOk викликається тільки після «OK» від контролера.
     */
    public void pause(Runnable onOk) {
        if (runState.get() != RunState.RUNNING || stateCommandPending) return;
        stateCommandPending = true;
        command("Пауза", "PAUSE",
                () -> {
                    stateCommandPending = false;
                    if (runState.get() == RunState.RUNNING) runState.set(RunState.PAUSED);
                    onOk.run();
                },
                () -> stateCommandPending = false);
    }

    public void resume(Runnable onOk) {
        if (runState.get() != RunState.PAUSED || stateCommandPending) return;
        stateCommandPending = true;
        command("Продовжити", "RESUME",
                () -> {
                    stateCommandPending = false;
                    if (runState.get() == RunState.PAUSED) runState.set(RunState.RUNNING);
                    onOk.run();
                },
                () -> stateCommandPending = false);
    }

    public void stop(Runnable onOk) {
        if (runState.get() == RunState.IDLE || stopping) return;
        stopping = true;
        command("Стоп", "STOP",
                () -> {
                    stopping = false;
                    runState.set(RunState.IDLE);
                    loaded.set(null);
                    onOk.run();
                },
                () -> stopping = false);
    }
}
