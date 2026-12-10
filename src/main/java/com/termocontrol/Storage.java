package com.termocontrol;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Читання/запис JSON-файлів. Папка з файлами задається в конструкторі. */
public class Storage {

    public static final Type SETTINGS = Settings.class;
    public static final Type PROTOCOLS = new TypeToken<List<Protocol>>() {}.getType();
    public static final Type HISTORY = new TypeToken<List<HistoryEntry>>() {}.getType();

    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final Path dir;

    public Storage(Path dir) { this.dir = dir; }

    public Path dir() { return dir; }
    public Path settingsFile()  { return dir.resolve("settings.json"); }
    public Path protocolsFile() { return dir.resolve("protocols.json"); }
    public Path historyFile()   { return dir.resolve("history.json"); }

    public <T> T read(Path file, Type type) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement tree = JsonParser.parseReader(reader);
            if (tree == null || tree.isJsonNull()) throw new IOException("файл порожній");
            if (type.equals(PROTOCOLS)) migrateProtocols(tree);
            T value = gson.fromJson(tree, type);
            if (value == null) throw new IOException("файл порожній");
            return value;
        } catch (JsonParseException e) {
            throw new IOException("некоректний формат файлу (" + e.getMessage() + ")", e);
        }
    }

    /** Старі файли зберігали час кроку в хвилинах («timeMin») — переводимо в секунди («timeSec»). */
    private static void migrateProtocols(JsonElement tree) {
        if (!tree.isJsonArray()) return;
        for (JsonElement protocol : tree.getAsJsonArray()) {
            if (!protocol.isJsonObject()) continue;
            JsonElement steps = protocol.getAsJsonObject().get("steps");
            if (steps == null || !steps.isJsonArray()) continue;
            for (JsonElement s : steps.getAsJsonArray()) {
                if (!s.isJsonObject()) continue;
                JsonObject step = s.getAsJsonObject();
                if (step.has("timeMin") && !step.has("timeSec")) {
                    step.addProperty("timeSec", Math.round(step.get("timeMin").getAsDouble() * 60));
                    step.remove("timeMin");
                }
            }
        }
    }

    /** Спочатку пишемо у тимчасовий файл, потім підміняємо — щоб збій посеред запису не знищив дані. */
    public void write(Path file, Object data) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, gson.toJson(data), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
