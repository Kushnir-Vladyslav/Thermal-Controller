package com.termocontrol;

import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;

import java.util.Optional;

/** Діалог з трьома полями P, I, D. Використовується і для PID «на льоту», і для стандартних значень. */
public final class PidDialog {

    private PidDialog() {}

    /** Повертає нові значення, якщо натиснули «Зберегти» і числа коректні; інакше — порожній Optional. */
    public static Optional<Settings.Pid> show(AppState state, String title, String header, Settings.Pid initial) {
        TextField pField = new TextField(Ui.num(initial.p()));
        TextField iField = new TextField(Ui.num(initial.i()));
        TextField dField = new TextField(Ui.num(initial.d()));

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));
        grid.addRow(0, new Label("P"), pField);
        grid.addRow(1, new Label("I"), iField);
        grid.addRow(2, new Label("D"), dField);

        ButtonType save = new ButtonType("Зберегти", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().addAll(save, cancel);
        dialog.getDialogPane().getStylesheets().setAll(state.stylesheets());
        if (state.owner != null) dialog.initOwner(state.owner);

        if (dialog.showAndWait().orElse(cancel) != save) return Optional.empty();
        try {
            return Optional.of(new Settings.Pid(Ui.parse(pField.getText()), Ui.parse(iField.getText()), Ui.parse(dField.getText())));
        } catch (NumberFormatException e) {
            state.log.error("Коефіцієнти PID мають бути числами. Зміни не збережено");
            return Optional.empty();
        }
    }
}
