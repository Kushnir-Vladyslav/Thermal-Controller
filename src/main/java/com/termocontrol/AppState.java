package com.termocontrol;

import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.Scene;
import javafx.stage.Window;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Усі спільні дані програми в одному місці. Вкладки отримують один і той самий AppState,
 * тому бачать одні й ті самі протоколи, історію, пристрій і журнал.
 */
public class AppState {

    public final AppLog log = new AppLog();
    public final Storage storage = new Storage(Path.of("data"));   // папка «data» поруч із програмою
    public final Device device = new Device(log);

    public final BooleanProperty showTolerance = new SimpleBooleanProperty(true);

    public final ObjectProperty<Settings.Theme> theme = new SimpleObjectProperty<>(Settings.Theme.LIGHT);
    /** Стандартні коефіцієнти PID: підставляються в поля нового протоколу. */
    public final ObjectProperty<Settings.Pid> defaultPid = new SimpleObjectProperty<>(new Settings.Pid(0, 0, 0));
    public final ObservableList<Protocol> protocols = FXCollections.observableArrayList();
    public final ObservableList<HistoryEntry> history = FXCollections.observableArrayList();

    /** Batch-номер виконання, що йде зараз (0 — нічого не виконується). */
    public final IntegerProperty activeBatch = new SimpleIntegerProperty(0);

    /** Керування запусками (пауза, запис на диск, зміни «на льоту»). */
    public final RunManager run = new RunManager(this);

    /** «Створити протокол на основі…»: головне вікно підставляє сюди відкриття редактора. */
    public Consumer<Protocol> newProtocolFrom = p -> { };

    /** Головне вікно — потрібне діалогам як «батьківське». */
    public Window owner;

    public AppState() {
        // Три файли: є — завантажуємо, немає — створюємо порожні (для налаштувань — значення за замовчуванням)
        Settings settings = loadOrCreate(storage.settingsFile(), Storage.SETTINGS, Settings.defaults(), "налаштувань");
        List<Protocol> loadedProtocols = loadOrCreate(storage.protocolsFile(), Storage.PROTOCOLS, new ArrayList<Protocol>(), "протоколів");
        List<HistoryEntry> loadedHistory = loadOrCreate(storage.historyFile(), Storage.HISTORY, new ArrayList<HistoryEntry>(), "історії");

        theme.set(settings.theme());
        defaultPid.set(settings.defaultPid());
        showTolerance.set(settings.showTolerance());
        protocols.setAll(unique(loadedProtocols));
        history.setAll(loadedHistory.stream().filter(Objects::nonNull).toList());
        recoverInterrupted();
        log.info("Дані завантажено: протоколів — " + protocols.size() + ", записів в історії — " + history.size());

        theme.addListener((o, a, b) -> saveSettings());        // тема і стандартний PID зберігаються одразу
        defaultPid.addListener((o, a, b) -> saveSettings());
        showTolerance.addListener((o, a, b) -> saveSettings());
    }

    // =====================================================================
    //  Завантаження / збереження
    // =====================================================================

    private <T> T loadOrCreate(Path file, Type type, T empty, String what) {
        try {
            if (!Files.exists(file)) {
                storage.write(file, empty);
                log.info("Створено порожній файл " + what + ": " + file);
                return empty;
            }
            return storage.read(file, type);
        } catch (IOException e) {
            log.error("Не вдалося прочитати файл " + what + ": " + e.getMessage());
            try {   // пошкоджений файл не затираємо, а відкладаємо вбік
                Path broken = file.resolveSibling(file.getFileName() + ".broken");
                Files.move(file, broken, StandardCopyOption.REPLACE_EXISTING);
                log.warn("Пошкоджений файл збережено як " + broken.getFileName());
            } catch (IOException ignored) { }
            return empty;
        }
    }

    public Settings currentSettings() {
        return new Settings(theme.get(), defaultPid.get(), showTolerance.get());
    }

    private List<Protocol> sortedProtocols() {
        return protocols.stream().sorted(Comparator.comparingInt(Protocol::number)).toList();
    }

    private List<HistoryEntry> sortedHistory() {
        return history.stream().sorted(Comparator.comparingInt(HistoryEntry::batch)).toList();
    }

    public void saveSettings()  { save(storage.settingsFile(), currentSettings(), "налаштування"); }
    public void saveProtocols() { save(storage.protocolsFile(), sortedProtocols(), "протоколи"); }
    public void saveHistory()   { save(storage.historyFile(), sortedHistory(), "історію"); }

    private void save(Path file, Object data, String what) {
        try {
            storage.write(file, data);
        } catch (IOException e) {
            log.error("Не вдалося зберегти " + what + ": " + e.getMessage());
        }
    }

    /** Запуски, що лишились «Виконується» (програму закрили чи вона впала), позначаємо як перервані. */
    private void recoverInterrupted() {
        boolean changed = false;
        for (int i = 0; i < history.size(); i++) {
            HistoryEntry e = history.get(i);
            if (!HistoryEntry.RUNNING.equals(e.status())) continue;
            long seconds = 0;
            try {   // тривалість беремо з останнього виміру, що встиг записатися
                List<Device.Telemetry> samples = RunRecorder.readSamples(RunRecorder.dir(storage.dir(), e.batch()).resolve("samples.csv"));
                if (!samples.isEmpty()) seconds = Math.round(samples.get(samples.size() - 1).t());
            } catch (IOException ignored) { }
            history.set(i, e.withResult(seconds, "Перервано"));
            log.warn("Batch №" + e.batch() + " не завершено коректно: позначено як «Перервано»");
            changed = true;
        }
        if (changed) saveHistory();
    }

    // =====================================================================
    //  Імпорт / експорт (меню «Файл»)
    // =====================================================================

    public void importSettings(Path file) throws IOException {
        Settings s = storage.read(file, Storage.SETTINGS);
        theme.set(s.theme());
        defaultPid.set(s.defaultPid());
        showTolerance.set(s.showTolerance());
        saveSettings();
    }

    public void importProtocols(Path file) throws IOException {
        List<Protocol> list = storage.read(file, Storage.PROTOCOLS);
        protocols.setAll(unique(list));
        saveProtocols();
    }

    /**
     * Імпорт історії: .zip (історія + дані запусків, як робить експорт) або «голий» history.json (без даних графіків).
     */
    public void importHistory(Path file) throws IOException {
        if (!file.toString().toLowerCase().endsWith(".zip")) {
            List<HistoryEntry> list = storage.read(file, Storage.HISTORY);
            history.setAll(list.stream().filter(Objects::nonNull).toList());
            saveHistory();
            return;
        }
        Path root = storage.dir().toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path pendingHistory = root.resolve("history.json.import");
        boolean hasHistory = false;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(file))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || !(name.equals("history.json") || name.startsWith("batches/"))) continue;
                Path target = name.equals("history.json") ? pendingHistory : root.resolve(name).normalize();
                if (!target.startsWith(root)) throw new IOException("небезпечний шлях в архіві: " + name);   // захист від zip-slip
                hasHistory |= name.equals("history.json");
                if (target.getParent() != null) Files.createDirectories(target.getParent());
                Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (!hasHistory) throw new IOException("в архіві немає history.json");
        try {
            List<HistoryEntry> list = storage.read(pendingHistory, Storage.HISTORY);   // спершу перевіряємо, потім підміняємо
            Files.move(pendingHistory, storage.historyFile(), StandardCopyOption.REPLACE_EXISTING);
            history.setAll(list.stream().filter(Objects::nonNull).toList());
        } finally {
            Files.deleteIfExists(pendingHistory);
        }
    }

    public void exportSettings(Path file) throws IOException  { storage.write(file, currentSettings()); }
    public void exportProtocols(Path file) throws IOException { storage.write(file, sortedProtocols()); }
    /** Експорт історії: .zip містить history.json і всі дані запусків (виміри, події, протоколи). */
    public void exportHistory(Path file) throws IOException {
        saveHistory();
        if (!file.toString().toLowerCase().endsWith(".zip")) {
            storage.write(file, sortedHistory());
            return;
        }
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            addToZip(zip, storage.historyFile(), "history.json");
            Path batches = storage.dir().resolve("batches");
            if (Files.isDirectory(batches)) {
                List<Path> files;
                try (Stream<Path> walk = Files.walk(batches)) { files = walk.filter(Files::isRegularFile).toList(); }
                for (Path f : files) addToZip(zip, f, storage.dir().relativize(f).toString().replace('\\', '/'));
            }
        }
    }

    private static void addToZip(ZipOutputStream zip, Path file, String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        Files.copy(file, zip);
        zip.closeEntry();
    }

    /** Видаляє з диска дані запуску (виміри, події, протокол) разом із записом в історії. */
    public void deleteBatchData(int batch) {
        Path dir = RunRecorder.dir(storage.dir(), batch);
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        } catch (IOException e) {
            log.warn("Не вдалося видалити дані batch №" + batch + ": " + e.getMessage());
        }
    }

    /** Протоколи з однаковим номером не можуть співіснувати — лишається останній. */
    private static List<Protocol> unique(List<Protocol> in) {
        Map<Integer, Protocol> map = new LinkedHashMap<>();
        for (Protocol p : in) if (p != null) map.put(p.number(), p);
        return new ArrayList<>(map.values());
    }

    /** Наступний batch-номер: на одиницю більший за найбільший в історії. */
    public int nextBatch() {
        return history.stream().mapToInt(HistoryEntry::batch).max().orElse(0) + 1;
    }

    // =====================================================================
    //  Тема
    // =====================================================================

    public List<String> stylesheets() {
        List<String> list = new ArrayList<>();
        list.add(resource("app.css"));
        if (theme.get() == Settings.Theme.DARK) list.add(resource("dark.css"));
        return list;
    }

    private String resource(String name) {
        return Objects.requireNonNull(getClass().getResource("/com/termocontrol/" + name), name).toExternalForm();
    }

    /** Для вікон, що живуть увесь час роботи програми: стиль оновлюється при зміні теми. */
    public void bindTheme(Scene scene) {
        Runnable apply = () -> scene.getStylesheets().setAll(stylesheets());
        apply.run();
        ChangeListener<Settings.Theme> listener = (o, a, b) -> apply.run();
        scene.getProperties().put("theme-listener", listener);   // тримається, поки живе сцена
        theme.addListener(new WeakChangeListener<>(listener));   // а властивість теми нічого не утримує
    }
}
