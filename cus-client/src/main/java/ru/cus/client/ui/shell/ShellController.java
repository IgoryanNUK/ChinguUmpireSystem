package ru.cus.client.ui.shell;

import javafx.fxml.FXML;
import ru.cus.client.ui.referee.RefereeView;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public final class ShellController {
    @FXML private BorderPane shell;
    @FXML private VBox sidebar, navigation;
    @FXML private Label brandLabel, brandSubtitle, menuCaption, breadcrumb, pageTitle, pageDescription, workspaceStatus;
    @FXML private Button collapseButton, themeButton, settingsButton;
    @FXML private ComboBox<Workspace> workspaceBox;
    @FXML private StackPane content;
    @FXML private VBox pageHeader;
    private boolean secretaryCollapsed;

    private final Map<Page, Node> cachedViews = new EnumMap<>(Page.class);
    private final Map<Page, Button> buttons = new EnumMap<>(Page.class);
    private boolean dark;
    private boolean collapsed;

    @FXML private void initialize() {
        workspaceBox.getItems().setAll(Workspace.values());
        workspaceBox.setValue(Workspace.SECRETARY);
        workspaceBox.valueProperty().addListener((obs, old, next) -> {
            if (next != null) configureWorkspace(next);
        });
        configureWorkspace(Workspace.SECRETARY);
    }

    private void configureWorkspace(Workspace workspace) {
        if (workspace == Workspace.REFEREE) { secretaryCollapsed = collapsed; collapsed = true; }
        else if (cachedViews.containsKey(Page.MATCHES) && buttons.containsKey(Page.MATCHES)) collapsed = secretaryCollapsed;
        navigation.getChildren().clear();
        buttons.clear();
        for (Page page : workspace.pages()) {
            Button b = new Button();
            b.getStyleClass().add("nav-button");
            b.setMaxWidth(Double.MAX_VALUE);
            b.setAlignment(Pos.CENTER_LEFT);
            b.setGraphic(icon(page.icon()));
            b.setAccessibleText(page.title());
            b.setTooltip(new Tooltip(page.title()));
            b.setOnAction(event -> show(page));
            buttons.put(page, b);
            navigation.getChildren().add(b);
        }
        workspaceStatus.setText(workspace.toString() + " · деморежим");
        refreshSidebar();
        show(workspace == Workspace.REFEREE ? Page.MATCHES : Page.OVERVIEW);
    }

    private Node icon(String path) {
        SVGPath svg = new SVGPath();
        svg.setContent(path);
        svg.getStyleClass().add("nav-icon");
        StackPane holder = new StackPane(svg);
        holder.setMinSize(24, 24);
        holder.setPrefSize(24, 24);
        holder.setMaxSize(24, 24);
        return holder;
    }

    private void show(Page page) {
        if (page != Page.MATCHES && cachedViews.get(Page.MATCHES) instanceof RefereeView referee) referee.pauseForNavigation();
        boolean judicial = page == Page.MATCHES;
        pageHeader.setVisible(!judicial);
        pageHeader.setManaged(!judicial);
        content.getStyleClass().remove("ref-content");
        if (judicial) content.getStyleClass().add("ref-content");
        breadcrumb.setText(judicial ? "Судейская система" : "Рабочее пространство  /  " + page.title());
        pageTitle.setText(page.title());
        pageDescription.setText(page.description());
        buttons.forEach((key, button) -> {
            button.getStyleClass().remove("nav-selected");
            if (key == page) button.getStyleClass().add("nav-selected");
        });
        settingsButton.getStyleClass().remove("nav-selected");
        if (page == Page.SETTINGS) settingsButton.getStyleClass().add("nav-selected");
        try {
            Node view = cachedViews.get(page);
            if (view == null) {
                view = switch (page) {
                    case OVERVIEW -> load("/fxml/overview.fxml");
                    case ATHLETES -> load("/fxml/athletes.fxml");
                    case MATCHES -> new RefereeView();
                    default -> placeholder(page);
                };
                cachedViews.put(page, view);
            }
            content.getChildren().setAll(view);
        } catch (IOException | RuntimeException e) {
            e.printStackTrace();
            Label error = new Label("Не удалось открыть раздел: " + page.title());
            error.getStyleClass().add("muted");
            content.getChildren().setAll(error);
        }
    }

    private Node load(String path) throws IOException {
        return FXMLLoader.load(Objects.requireNonNull(getClass().getResource(path)));
    }

    private Node placeholder(Page page) {
        Label caption = new Label(page.title());
        caption.getStyleClass().add("section-title");
        Label text = new Label("Раздел пока не реализован. Данные не сохраняются.");
        text.getStyleClass().add("muted");
        text.setWrapText(true);
        VBox box = new VBox(12, icon(page.icon()), caption, text);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("panel");
        return box;
    }

    @FXML private void toggleTheme() {
        dark = !dark;
        shell.getStyleClass().remove("dark");
        if (dark) shell.getStyleClass().add("dark");
        themeButton.setText(dark ? "Светлая тема" : "Тёмная тема");
    }

    @FXML private void toggleSidebar() { collapsed = !collapsed; refreshSidebar(); }

    private void refreshSidebar() {
        double width = collapsed ? 68 : 224;
        sidebar.setMinWidth(width);
        sidebar.setPrefWidth(width);
        sidebar.setMaxWidth(width);
        brandLabel.setVisible(!collapsed);
        brandLabel.setManaged(!collapsed);
        brandSubtitle.setVisible(!collapsed);
        brandSubtitle.setManaged(!collapsed);
        menuCaption.setVisible(!collapsed);
        menuCaption.setManaged(!collapsed);
        collapseButton.setText(collapsed ? "»" : "«");
        collapseButton.setTooltip(new Tooltip(collapsed ? "Развернуть меню" : "Свернуть меню"));
        buttons.forEach((page, button) -> {
            button.setText(collapsed ? "" : page.title());
            button.setAlignment(collapsed ? Pos.CENTER : Pos.CENTER_LEFT);
        });
        settingsButton.setText(collapsed ? "" : Page.SETTINGS.title());
        settingsButton.setGraphic(icon(Page.SETTINGS.icon()));
        settingsButton.setAlignment(collapsed ? Pos.CENTER : Pos.CENTER_LEFT);
    }

    @FXML private void openSettings() { show(Page.SETTINGS); }
}
