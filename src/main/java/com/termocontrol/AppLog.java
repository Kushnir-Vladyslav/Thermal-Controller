package com.termocontrol;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.time.LocalDateTime;

/**
 * Єдиний журнал повідомлень. Будь-яка частина програми пише сюди (log.success(...), log.error(...)),
 * а головне вікно саме показує спливаючі повідомлення, і вони ж лишаються у вікні «Лог».
 */
public class AppLog {

    public enum Level { INFO, SUCCESS, WARN, ERROR }

    public record Entry(LocalDateTime time, Level level, String message) {}

    private static final int MAX_ENTRIES = 2000;

    private final ObservableList<Entry> entries = FXCollections.observableArrayList();

    public ObservableList<Entry> entries() { return entries; }

    public void info(String message)    { log(Level.INFO, message); }
    public void success(String message) { log(Level.SUCCESS, message); }
    public void warn(String message)    { log(Level.WARN, message); }
    public void error(String message)   { log(Level.ERROR, message); }

    /** Можна викликати з будь-якого потоку (наприклад, з потоку, що читає COM-порт). */
    public void log(Level level, String message) {
        Entry entry = new Entry(LocalDateTime.now(), level, message);
        if (Platform.isFxApplicationThread()) append(entry);
        else Platform.runLater(() -> append(entry));
    }

    private void append(Entry entry) {
        entries.add(entry);
        if (entries.size() > MAX_ENTRIES) entries.remove(0, entries.size() - MAX_ENTRIES);
    }
}
