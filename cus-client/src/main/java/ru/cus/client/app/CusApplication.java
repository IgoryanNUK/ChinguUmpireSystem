package ru.cus.client.app;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import ru.cus.client.config.ClientSettings;
import ru.cus.client.config.InstallationMode;
import ru.cus.client.ui.startup.StartupController;
import ru.cus.client.ui.BrandAssets;
import ru.cus.client.ui.referee.ScoreboardWindow;

import java.io.IOException;
import java.util.Objects;

public final class CusApplication extends Application {
    @Override
    public void start(Stage stage) throws IOException {
        boolean demo = getParameters().getRaw().contains("--demo");
        FXMLLoader loader = new FXMLLoader(Objects.requireNonNull(getClass().getResource(
                demo ? "/fxml/shell.fxml" : "/fxml/startup.fxml")));
        Parent root = loader.load();
        Scene scene = new Scene(root, demo ? 1280 : 780, demo ? 800 : 540);
        for (String style : new String[]{"theme.css", "components.css", "referee.css", "startup.css"}) {
            scene.getStylesheets().add(Objects.requireNonNull(
                    getClass().getResource("/styles/" + style)).toExternalForm());
        }
        if (Font.getFamilies().contains("Inter")) root.setStyle("-fx-font-family: 'Inter';");
        if (!demo) {
            String mode = getParameters().getNamed().getOrDefault("installation",
                    System.getProperty("cus.installation", "full"));
            StartupController controller = loader.getController();
            controller.configure(InstallationMode.parse(mode), new ClientSettings());
            stage.setOnCloseRequest(event -> controller.onClose(event, stage));
        }
        stage.setTitle(demo ? "Chingu Umpire System — деморежим" : "Chingu Umpire System");
        stage.setMinWidth(demo ? 980 : 560);
        stage.setMinHeight(demo ? 650 : 480);
        stage.setScene(scene);
        BrandAssets.installIcon(stage);stage.show();
        ScoreboardWindow.shared().open(stage,null);stage.setOnHidden(event->ScoreboardWindow.shared().close());
    }

    public static void main(String[] args) { launch(args); }
}
