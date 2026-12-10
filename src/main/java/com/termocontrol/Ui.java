package com.termocontrol;

import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.transform.Transform;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Дрібні спільні помічники: числа, час, діалог підтвердження. */
public final class Ui {

    private static final DecimalFormat FORMAT =
            new DecimalFormat("0.######", DecimalFormatSymbols.getInstance(Locale.ROOT));

    private Ui() {}

    /** 500.0 → «500», 0.5 → «0.5» (завжди з крапкою, незалежно від мови системи). */
    public static String num(double v) {
        return FORMAT.format(v);
    }

    /** Приймає і «0.5», і «0,5». Кидає NumberFormatException, якщо це не число. */
    public static double parse(String text) {
        double v = Double.parseDouble(text.trim().replace(',', '.'));
        if (Double.isNaN(v) || Double.isInfinite(v)) throw new NumberFormatException(text);
        return v;
    }

    /** «01:30:00» → 5400 секунд. Повертає null, якщо формат неправильний (потрібно рівно три частини). */
    public static Long parseTime(String text) {
        String[] parts = text.trim().split(":");
        if (parts.length != 3) return null;
        try {
            long h = Long.parseLong(parts[0].trim());
            long m = Long.parseLong(parts[1].trim());
            long s = Long.parseLong(parts[2].trim());
            if (h < 0 || m < 0 || s < 0) return null;
            return h * 3600 + m * 60 + s;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 5400 → «01:30:00». */
    public static String duration(long seconds) {
        return String.format("%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
    }

    /** Зберігає вузол (наприклад, графік) у PNG удвічі більшої роздільності. */
    public static void savePng(Node node, Path file) throws IOException {
        SnapshotParameters params = new SnapshotParameters();
        params.setTransform(Transform.scale(2, 2));
        WritableImage image = node.snapshot(params, null);
        PixelReader reader = image.getPixelReader();
        int w = (int) image.getWidth();
        int h = (int) image.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) out.setRGB(x, y, reader.getArgb(x, y));
        }
        if (!ImageIO.write(out, "png", file.toFile())) throw new IOException("формат PNG недоступний");
    }

    public static boolean confirm(AppState state, String title, String question) {
        ButtonType yes = new ButtonType("Так", ButtonBar.ButtonData.YES);
        ButtonType no = new ButtonType("Ні", ButtonBar.ButtonData.NO);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, question, yes, no);
        alert.setTitle(title);
        alert.setHeaderText(null);
        if (state.owner != null) alert.initOwner(state.owner);
        alert.getDialogPane().getStylesheets().setAll(state.stylesheets());
        return alert.showAndWait().orElse(no) == yes;
    }
}
