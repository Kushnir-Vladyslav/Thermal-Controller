package com.termocontrol;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.application.Application;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class MainApp extends Application {

    private AppState state;
    private Stage stage;
    private LogWindow logWindow;

    private final List<Menu> connectionMenus = new ArrayList<>();   // індикатор підключення є і зліва, і справа
    private final VBox toastBox = new VBox(6);
    private RadioMenuItem lightItem;
    private RadioMenuItem darkItem;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        state = new AppState();          // тут же завантажуються (або створюються) три файли
        state.owner = stage;
        logWindow = new LogWindow(state, stage);

        ProtocolsTab protocolsTab = new ProtocolsTab(state);
        TabPane tabs = new TabPane(new HistoryTab(state), protocolsTab, new ControlTab(state));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.setSide(Side.TOP);                      // ← Side.BOTTOM, якщо вкладки потрібні внизу
        tabs.getSelectionModel().select(2);          // «Керування»
        state.newProtocolFrom = base -> {            // кнопка «Створити протокол на основі цього» у вікні перегляду історії
            if (protocolsTab.startNewFrom(base)) {
                tabs.getSelectionModel().select(protocolsTab);
                stage.toFront();
            }
        };

        BorderPane content = new BorderPane();
        content.setTop(createTopBar());
        content.setCenter(tabs);

        // спливаючі повідомлення лежать поверх усього вікна, у лівому нижньому куті
        toastBox.setAlignment(Pos.BOTTOM_RIGHT);
        toastBox.setFillWidth(false);                // кожне повідомлення — завширшки з власний текст
        toastBox.setPadding(new Insets(0, 14, 14, 0));
        toastBox.setPickOnBounds(false);
        toastBox.setMouseTransparent(true);          // не заважають клікати по тому, що під ними
        StackPane root = new StackPane(content, toastBox);
        StackPane.setAlignment(toastBox, Pos.BOTTOM_RIGHT);

        Scene scene = new Scene(root, 1200, 760);
        state.bindTheme(scene);

        stage.setTitle("Термоконтролер");
        stage.setMinWidth(1000);                     // менше цього вікно зменшити не можна
        stage.setMinHeight(650);
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> {
            if (state.device.runState().get() != Device.RunState.IDLE
                    && !Ui.confirm(state, "Вихід", "Виконання протоколу триває. Закрити програму?")) {
                e.consume();
            }
        });
        stage.show();

        state.log.entries().forEach(this::showToast);   // повідомлення, що з'явилися ще під час запуску
        state.log.entries().addListener((ListChangeListener<AppLog.Entry>) c -> {
            while (c.next()) {
                if (c.wasAdded()) c.getAddedSubList().forEach(this::showToast);
            }
        });

        state.device.startScanning();   // фонове опитування портів; перше ж опитування запускає автопідключення
    }

    @Override
    public void stop() {
        state.device.stopScanning();
    }

    // =====================================================================
    //  Меню
    // =====================================================================

    private HBox createTopBar() {
        // --- індикатор підключення «слухає» пристрій: будь-яка зміна стану чи списку оновлює обидва індикатори ---
        Device device = state.device;
        device.connected().addListener((o, a, b) -> refreshConnectionMenus());
        device.connecting().addListener((o, a, b) -> refreshConnectionMenus());
        device.current().addListener((o, a, b) -> refreshConnectionMenus());
        device.options().addListener((ListChangeListener<Device.Option>) c -> refreshConnectionMenus());

        // --- Файл ---
        Menu importMenu = new Menu("Імпорт");
        Menu exportMenu = new Menu("Експорт");
        for (Kind kind : kinds()) {
            importMenu.getItems().add(item(kind.menuTitle(), () -> doImport(kind)));
            exportMenu.getItems().add(item(kind.menuTitle(), () -> doExport(kind)));
        }
        MenuItem exit = item("Вихід", () -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
        exit.setAccelerator(KeyCombination.keyCombination("Shortcut+Q"));
        Menu file = new Menu("Файл");
        file.getItems().addAll(importMenu, exportMenu, new SeparatorMenuItem(), exit);

        // --- Інтерфейс ---
        ToggleGroup group = new ToggleGroup();
        lightItem = new RadioMenuItem("Світла");
        darkItem = new RadioMenuItem("Темна");
        lightItem.setToggleGroup(group);
        darkItem.setToggleGroup(group);
        lightItem.setOnAction(e -> state.theme.set(Settings.Theme.LIGHT));
        darkItem.setOnAction(e -> state.theme.set(Settings.Theme.DARK));
        state.theme.addListener((o, a, b) -> syncThemeItems());   // теж спрацює, коли тему змінить імпорт
        syncThemeItems();
        Menu themeMenu = new Menu("Тема");
        themeMenu.getItems().addAll(lightItem, darkItem);
        Menu ui = new Menu("Інтерфейс");
        ui.getItems().add(themeMenu);

        // --- Налаштування ---
        Menu settings = new Menu("Налаштування");
        settings.getItems().add(item("Стандартні значення PID…", () ->
                PidDialog.show(state, "Стандартні значення PID", "Підставляються в нові протоколи", state.defaultPid.get())
                        .ifPresent(pid -> {
                            state.defaultPid.set(pid);
                            state.log.success("Стандартні значення PID збережено");
                        })));

        // --- Лог: меню без пунктів із Label у ролі кнопки ---
        Label logLabel = new Label("Лог");
        logLabel.setOnMouseClicked(e -> logWindow.show());
        Menu log = new Menu();
        log.setGraphic(logLabel);

        MenuBar left = new MenuBar(createConnectionMenu(), file, ui, settings, log);
        MenuBar right = new MenuBar(createConnectionMenu());   // той самий індикатор з правого боку
        refreshConnectionMenus();

        HBox bar = new HBox(left, right);
        HBox.setHgrow(left, Priority.ALWAYS);                  // ліва панель розтягується, права притиснута вправо
        return bar;
    }

    /** Створює меню підключення (кольоровий напис + список пристроїв). Можна створити скільки завгодно копій. */
    private Menu createConnectionMenu() {
        Menu menu = new Menu();
        menu.setGraphic(new Label());
        menu.setOnShowing(e -> fillConnectionMenu(menu));   // перед відкриттям список завжди свіжий
        connectionMenus.add(menu);
        return menu;
    }

    private void refreshConnectionMenus() {
        Device device = state.device;
        for (Menu menu : connectionMenus) {
            Label label = (Label) menu.getGraphic();
            label.getStyleClass().removeAll("conn-on", "conn-off", "conn-busy");
            if (device.connecting().get()) {
                label.setText("● Підключення…");
                label.getStyleClass().add("conn-busy");
            } else if (device.connected().get()) {
                label.setText("● " + device.current().get().title());
                label.getStyleClass().add("conn-on");
            } else {
                label.setText("● Не підключено");
                label.getStyleClass().add("conn-off");
            }
            // Меню, яке зараз відкрите, не чіпаємо: воно оновиться під час наступного відкриття
            if (!menu.isShowing()) fillConnectionMenu(menu);
        }
    }

    private void fillConnectionMenu(Menu menu) {
        Device device = state.device;
        menu.getItems().clear();
        for (Device.Option option : device.options()) {
            boolean isCurrent = device.connected().get() && option.equals(device.current().get());
            MenuItem mi = item((isCurrent ? "✓ " : "") + option.title(), () -> device.connect(option));
            mi.setDisable(device.connecting().get() || isCurrent);
            menu.getItems().add(mi);
        }
        if (device.options().isEmpty()) {
            MenuItem none = new MenuItem("(пристроїв не знайдено)");
            none.setDisable(true);
            menu.getItems().add(none);
        }
        if (device.connected().get()) {
            menu.getItems().addAll(new SeparatorMenuItem(), item("Відключити", device::disconnect));
        }
    }

    private void syncThemeItems() {
        boolean dark = state.theme.get() == Settings.Theme.DARK;
        lightItem.setSelected(!dark);
        darkItem.setSelected(dark);
    }

    private MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(e -> action.run());
        return item;
    }

    // =====================================================================
    //  Імпорт / експорт
    // =====================================================================

    private interface IoAction { void run(Path file) throws IOException; }

    private record Kind(String name, String menuTitle, String fileName, boolean blockedWhileRunning,
                        IoAction importAction, IoAction exportAction) {}

    private List<Kind> kinds() {
        return List.of(
                new Kind("налаштування", "Налаштування…", "settings.json", false, state::importSettings, state::exportSettings),
                new Kind("історія", "Історія…", "history.zip", true, state::importHistory, state::exportHistory),
                new Kind("протоколи", "Протоколи…", "protocols.json", false, state::importProtocols, state::exportProtocols));
    }

    private FileChooser chooser(String title, String fileName) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        if (fileName != null && fileName.endsWith(".zip") || title.contains("історія")) {   // історія: архів із даними запусків
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Архів історії (з графіками)", "*.zip"));
        }
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Файли JSON", "*.json"));
        if (fileName != null) chooser.setInitialFileName(fileName);
        return chooser;
    }

    private void doImport(Kind kind) {
        if (kind.blockedWhileRunning() && state.device.runState().get() != Device.RunState.IDLE) {
            state.log.warn("Імпорт неможливий, поки виконується протокол");
            return;
        }
        File file = chooser("Імпорт: " + kind.name(), null).showOpenDialog(stage);
        if (file == null) return;
        if (!Ui.confirm(state, "Імпорт", "Замінити поточні дані («" + kind.name() + "») вмістом файлу " + file.getName() + "?")) return;
        try {
            kind.importAction().run(file.toPath());
            state.log.success("Імпортовано «" + kind.name() + "» з файлу " + file.getName());
        } catch (IOException e) {
            state.log.error("Помилка імпорту (" + file.getName() + "): " + e.getMessage());
        }
    }

    private void doExport(Kind kind) {
        File file = chooser("Експорт: " + kind.name(), kind.fileName()).showSaveDialog(stage);
        if (file == null) return;
        try {
            kind.exportAction().run(file.toPath());
            state.log.success("Експортовано «" + kind.name() + "» у файл " + file.getName());
        } catch (IOException e) {
            state.log.error("Помилка експорту (" + file.getName() + "): " + e.getMessage());
        }
    }

    // =====================================================================
    //  Спливаючі повідомлення
    // =====================================================================

    private void showToast(AppLog.Entry entry) {
        Label toast = new Label(entry.message());
        toast.setWrapText(true);
        toast.setMaxWidth(460);
        toast.getStyleClass().addAll("toast", "toast-" + entry.level().name().toLowerCase());
        toastBox.getChildren().add(toast);
        if (toastBox.getChildren().size() > 5) toastBox.getChildren().remove(0);

        PauseTransition stay = new PauseTransition(Duration.seconds(entry.level() == AppLog.Level.ERROR ? 7 : 4));
        FadeTransition fade = new FadeTransition(Duration.millis(600), toast);
        fade.setToValue(0);
        SequentialTransition life = new SequentialTransition(stay, fade);
        life.setOnFinished(e -> toastBox.getChildren().remove(toast));
        life.play();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
