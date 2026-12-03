package ru.cus.client.app;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import java.io.IOException;
import java.util.Objects;

public final class CusApplication extends Application {
    @Override
    public void start(Stage stage) throws IOException {
        Parent root = FXMLLoader.load(Objects.requireNonNull(
                getClass().getResource("/fxml/shell.fxml")));
        Scene scene = new Scene(root, 1280, 800);
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/styles/theme.css")).toExternalForm());
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/styles/components.css")).toExternalForm());
        scene.getStylesheets().add(Objects.requireNonNull(
                getClass().getResource("/styles/referee.css")).toExternalForm());
        if (Font.getFamilies().contains("Inter")) {
            root.setStyle("-fx-font-family: 'Inter';");
        }
        stage.setTitle("CUS — Управление соревнованиями");
        stage.setMinWidth(980);
        stage.setMinHeight(650);
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) { launch(args); }
}
