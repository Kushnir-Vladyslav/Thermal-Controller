package com.termocontrol;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.format.DateTimeFormatter;

/** Окреме вікно з усіма повідомленнями за сеанс. */
public class LogWindow {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Stage stage = new Stage();

    public LogWindow(AppState state, Window owner) {
        TableView<AppLog.Entry> table = new TableView<>(state.log.entries());
        table.setPlaceholder(new Label("Повідомлень поки немає"));

        TableColumn<AppLog.Entry, String> timeCol = new TableColumn<>("Час");
        timeCol.setPrefWidth(80);
        timeCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue().time().format(TIME)));
        TableColumn<AppLog.Entry, String> levelCol = new TableColumn<>("Тип");
        levelCol.setPrefWidth(90);
        levelCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(levelName(cd.getValue().level())));
        TableColumn<AppLog.Entry, String> messageCol = new TableColumn<>("Повідомлення");
        messageCol.setPrefWidth(560);
        messageCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue().message()));
        // сортування вимкнено: інакше клік по заголовку переставив би самий журнал
        for (TableColumn<AppLog.Entry, String> c : java.util.List.of(timeCol, levelCol, messageCol)) c.setSortable(false);
        table.getColumns().add(timeCol);
        table.getColumns().add(levelCol);
        table.getColumns().add(messageCol);
        messageCol.prefWidthProperty().bind(table.widthProperty()
                .subtract(timeCol.widthProperty()).subtract(levelCol.widthProperty()).subtract(22));

        table.setRowFactory(tv -> new javafx.scene.control.TableRow<>() {
            @Override protected void updateItem(AppLog.Entry e, boolean empty) {
                super.updateItem(e, empty);
                getStyleClass().removeAll("log-info", "log-success", "log-warn", "log-error");
                if (!empty && e != null) getStyleClass().add("log-" + e.level().name().toLowerCase());
            }
        });

        // нові повідомлення — прокручуємо до кінця
        state.log.entries().addListener((ListChangeListener<AppLog.Entry>) c ->
                Platform.runLater(() -> table.scrollTo(table.getItems().size() - 1)));

        Scene scene = new Scene(table, 780, 420);
        state.bindTheme(scene);
        stage.initOwner(owner);
        stage.setTitle("Лог");
        stage.setScene(scene);
        stage.setMinWidth(450);
        stage.setMinHeight(250);
    }

    public void show() {
        if (stage.isShowing()) {
            stage.toFront();
        } else {
            stage.show();
        }
    }

    private static String levelName(AppLog.Level level) {
        return switch (level) {
            case INFO -> "Інфо";
            case SUCCESS -> "Успіх";
            case WARN -> "Увага";
            case ERROR -> "Помилка";
        };
    }
}
