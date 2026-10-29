package com.termocontrol;


import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.Observable;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

public class MainApp extends Application {

    // Спільні дані: і вкладка «Протоколи», і вкладка «Керування» працюють з одним списком.
    // extractor каже списку оновлюватись, коли змінюється назва протоколу.
    private final ObservableList<Protocol> protocols =
            FXCollections.observableArrayList(p -> new Observable[]{p.nameProperty()});

    @Override
    public void start(Stage stage) {
        // тестові протоколи, щоб було що показувати
        Protocol annealing = new Protocol("Відпал 500 °C");
        annealing.getSteps().add(new Protocol.Step(500, 10, 60));
        annealing.getSteps().add(new Protocol.Step(20, 5, 0));
        protocols.add(annealing);
        protocols.add(new Protocol("Швидкий нагрів"));
        protocols.get(1).getSteps().add(new Protocol.Step(120, 20, 5));

        // ---------- вкладки ----------
        HistoryTab historyTab = new HistoryTab();
        ProtocolsTab protocolsTab = new ProtocolsTab(protocols);
        ControlTab controlTab = new ControlTab(protocols);

        TabPane tabPane = new TabPane(historyTab, protocolsTab, controlTab);
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.setSide(Side.TOP);          // ← зміни на Side.BOTTOM, якщо хочеш вкладки внизу
        tabPane.getSelectionModel().select(controlTab);

        // ---------- каркас вікна ----------
        BorderPane root = new BorderPane();
        root.setTop(createMenuBar());
        root.setCenter(tabPane);

        stage.setTitle("Термоконтролер");
        stage.setScene(new Scene(root, 1000, 650));
        stage.show();
    }

    private MenuBar createMenuBar() {
        // --- Файл ---
        MenuItem open = item("Відкрити протокол…", () -> System.out.println("TODO: відкрити"));
        MenuItem save = item("Зберегти", () -> System.out.println("TODO: зберегти"));
        save.setAccelerator(KeyCombination.keyCombination("Shortcut+S"));
        MenuItem exit = item("Вихід", Platform::exit);
        Menu file = new Menu("Файл");
        file.getItems().addAll(open, save, new SeparatorMenuItem(), exit);

        // --- Інтерфейс ---
        Menu ui = new Menu("Інтерфейс");
        ui.getItems().addAll(
                item("Тема…", () -> System.out.println("TODO: тема")),
                item("Мова…", () -> System.out.println("TODO: мова")));

        // --- Налаштування ---
        Menu settings = new Menu("Налаштування");
        settings.getItems().add(item("З'єднання з контролером…", () -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle("З'єднання");
            alert.setHeaderText(null);
            alert.setContentText("Тут буде вибір COM-порту та швидкості обміну.");
            alert.showAndWait();
        }));

        return new MenuBar(file, ui, settings);
    }

    /** Маленький помічник, щоб не писати щоразу new MenuItem + setOnAction. */
    private MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }

    public static void main(String[] args) {
        launch(args);
    }
}