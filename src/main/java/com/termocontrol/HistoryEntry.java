package com.termocontrol;

/** Один запуск («спікання»). Записи незмінні: щоб щось змінити, створюється нова копія. */
public record HistoryEntry(int batch, int protocolNumber, String protocolName, String startedAt,
                           long durationSec, String status, String description) {

    public static final String RUNNING = "Виконується";

    public HistoryEntry {
        protocolName = protocolName == null ? "" : protocolName;
        startedAt = startedAt == null ? "" : startedAt;
        status = status == null ? "" : status;
        description = description == null ? "" : description;
    }

    public HistoryEntry withResult(long durationSec, String status) {
        return new HistoryEntry(batch, protocolNumber, protocolName, startedAt, durationSec, status, description);
    }

    public HistoryEntry withDescription(String description) {
        return new HistoryEntry(batch, protocolNumber, protocolName, startedAt, durationSec, status, description);
    }
}
