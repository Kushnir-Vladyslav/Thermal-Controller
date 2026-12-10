package com.termocontrol;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Запис одного запуску в папку data/batches/batch-NNNN/:
 *   samples.csv   — виміри (дописуються по ходу, тож не пропадуть навіть при збої програми);
 *   events.csv    — події: старт, пауза, продовження, зміна PID/кроків, аварія, завершення;
 *   protocol.json — кінцевий протокол (з усіма змінами по ходу запуску).
 */
public class RunRecorder {

    public record Event(double t, String type, String text) {}

    private static final String SAMPLES_HEADER =
            "time_s,protocol_time_s,step,setpoint_C,temperature_C,deviation_C,allowed_deviation_C,state";
    private static final String EVENTS_HEADER = "time_s,event,details";

    private final Storage storage;
    private final AppLog log;
    private final Path dir;
    private BufferedWriter samples;
    private BufferedWriter events;
    private boolean failed;

    public static Path dir(Path dataDir, int batch) {
        return dataDir.resolve("batches").resolve(String.format("batch-%04d", batch));
    }

    public RunRecorder(Storage storage, int batch, Protocol protocol, AppLog log) {
        this.storage = storage;
        this.log = log;
        this.dir = dir(storage.dir(), batch);
        try {
            Files.createDirectories(dir);
            samples = Files.newBufferedWriter(dir.resolve("samples.csv"), StandardCharsets.UTF_8);
            events = Files.newBufferedWriter(dir.resolve("events.csv"), StandardCharsets.UTF_8);
            write(samples, SAMPLES_HEADER);
            write(events, EVENTS_HEADER);
        } catch (IOException e) {
            fail(e);
        }
        saveProtocol(protocol);
    }

    public void sample(Device.Telemetry t) {
        write(samples, String.join(",", Ui.num(t.t()), Ui.num(t.protocolT()), String.valueOf(t.step()),
                Ui.num(t.setpoint()), Ui.num(t.temperature()), Ui.num(t.deviation()),
                Double.isNaN(t.allowedDeviation()) ? "" : Ui.num(t.allowedDeviation()),
                t.paused() ? "pause" : "run"));
    }

    public void event(double t, String type, String text) {
        write(events, Ui.num(t) + "," + csv(type) + "," + csv(text));
    }

    /** Перезаписує кінцевий протокол (викликається при старті і після кожної зміни PID чи кроків). */
    public void saveProtocol(Protocol protocol) {
        if (failed || protocol == null) return;
        try {
            storage.write(dir.resolve("protocol.json"), protocol);
        } catch (IOException e) {
            fail(e);
        }
    }

    public void close() {
        for (BufferedWriter w : new BufferedWriter[]{samples, events}) {
            try { if (w != null) w.close(); } catch (IOException ignored) { }
        }
    }

    private void write(BufferedWriter w, String line) {
        if (failed || w == null) return;
        try {
            w.write(line);
            w.newLine();
            w.flush();
        } catch (IOException e) {
            fail(e);
        }
    }

    /** Помилка диска не повинна зупиняти нагрів — просто повідомляємо один раз. */
    private void fail(IOException e) {
        if (failed) return;
        failed = true;
        log.error("Запис даних запуску припинено: " + e.getMessage());
    }

    private static String csv(String s) {
        return "\"" + s.replace("\"", "\"\"").replace('\n', ' ') + "\"";
    }

    // =====================================================================
    //  Читання (для вікна перегляду історії)
    // =====================================================================

    public static List<Device.Telemetry> readSamples(Path file) throws IOException {
        List<Device.Telemetry> list = new ArrayList<>();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 1; i < lines.size(); i++) {   // перший рядок — заголовок
            String[] c = lines.get(i).split(",", -1);
            if (c.length < 8) continue;
            try {
                list.add(new Device.Telemetry(Double.parseDouble(c[0]), Double.parseDouble(c[1]), Double.NaN,
                        Integer.parseInt(c[2]), Double.parseDouble(c[3]), Double.parseDouble(c[4]),
                        c[6].isEmpty() ? Double.NaN : Double.parseDouble(c[6]), c[7].equals("pause"),
                        Device.Phase.RUNNING, ""));
            } catch (NumberFormatException ignored) { }   // пошкоджений (напр. недописаний) рядок пропускаємо
        }
        return list;
    }

    public static List<Event> readEvents(Path file) throws IOException {
        List<Event> list = new ArrayList<>();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 1; i < lines.size(); i++) {
            List<String> c = parseCsvLine(lines.get(i));
            if (c.size() < 3) continue;
            try {
                list.add(new Event(Double.parseDouble(c.get(0)), c.get(1), c.get(2)));
            } catch (NumberFormatException ignored) { }
        }
        return list;
    }

    /** Мінімальний розбір рядка CSV із полями в лапках. */
    private static List<String> parseCsvLine(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else if (ch == '"') quoted = false;
                else cur.append(ch);
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        out.add(cur.toString());
        return out;
    }
}
