package com.termocontrol;

import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.util.StringConverter;

/**
 * Комірка таблиці, яка зберігає введене не лише по Enter, а й коли користувач
 * клікнув деінде (інша комірка, інше поле, кнопка). Esc, як і раніше, скасовує.
 */
public class FocusCommitCell<S, T> extends TextFieldTableCell<S, T> {

    private boolean escapePressed;
    private boolean committing;   // захист від повторного входу: зберігання саме викликає скасування від таблиці

    public FocusCommitCell(StringConverter<T> converter) {
        super(converter);
    }

    /** Підкласи можуть заборонити редагування окремих комірок. */
    protected boolean canEdit() {
        return true;
    }

    @Override
    public void startEdit() {
        if (!canEdit()) return;
        super.startEdit();
        escapePressed = false;
        if (isEditing() && getGraphic() instanceof TextField field
                && field.getProperties().putIfAbsent("focus-commit", Boolean.TRUE) == null) {
            // поле втратило фокус (клік по іншому полю чи кнопці) → зберігаємо
            field.focusedProperty().addListener((o, was, now) -> {
                if (!now && isEditing() && !escapePressed) commitEdit(getConverter().fromString(field.getText()));
            });
            field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
                if (e.getCode() == KeyCode.ESCAPE) escapePressed = true;
            });
        }
    }

    @Override
    public void commitEdit(T newValue) {
        if (committing) return;
        committing = true;
        try {
            super.commitEdit(newValue);
        } finally {
            committing = false;
        }
    }

    /** Таблиця скасовує редагування, коли клікнути по іншій комірці — замість скасування зберігаємо. */
    @Override
    public void cancelEdit() {
        if (!committing && isEditing() && !escapePressed && getGraphic() instanceof TextField field) {
            T value = getConverter().fromString(field.getText());
            // Таблиця вже скинула «поточну позицію редагування», а подія збереження бере позицію саме звідти.
            // Повертаємо її, щоб обробник onEditCommit отримав правильний рядок.
            TableView<S> table = getTableView();
            if (table != null && table.getEditingCell() == null) table.edit(getIndex(), getTableColumn());
            commitEdit(value);
            return;
        }
        super.cancelEdit();
    }
}
