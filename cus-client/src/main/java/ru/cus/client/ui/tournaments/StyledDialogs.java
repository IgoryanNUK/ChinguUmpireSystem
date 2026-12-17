package ru.cus.client.ui.tournaments;

import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.StageStyle;

/** A small owned modal without OS chrome or stock alert artwork. */
public final class StyledDialogs {
    private StyledDialogs() {}
    public static void style(Dialog<?> dialog, Node owner, boolean dark) {
        dialog.initStyle(StageStyle.UNDECORATED);
        if(owner.getScene()!=null) {
            dialog.initOwner(owner.getScene().getWindow());
            dialog.getDialogPane().getStylesheets().setAll(owner.getScene().getStylesheets());
        }
        DialogPane pane=dialog.getDialogPane();
        pane.getStyleClass().addAll("startup-dialog","cus-dialog");
        if(dark) pane.getStyleClass().add("dark");
        pane.setMinWidth(450); pane.setPrefWidth(490);
        dialog.setResizable(true);
        pane.contentProperty().addListener((o,old,content)->{
            if(content instanceof javafx.scene.layout.Region r){
                r.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
                r.prefHeightProperty().addListener((obs,a,b)->resize(dialog));
            }
        });
        dialog.setOnShown(e->resize(dialog));
    }
    public static void resize(Dialog<?> dialog){
        javafx.application.Platform.runLater(()->{
            if(!dialog.isShowing())return;
            DialogPane pane=dialog.getDialogPane();
            pane.applyCss();pane.layout();
            if(pane.getScene()!=null&&pane.getScene().getWindow() instanceof javafx.stage.Stage stage)stage.sizeToScene();
        });
    }
    public static VBox content(String title,Node... nodes) {
        Label heading=new Label(title); heading.getStyleClass().add("section-title"); heading.setWrapText(true);
        VBox box=new VBox(14,heading); box.getChildren().addAll(nodes); return box;
    }
    public static boolean confirm(Node owner,boolean dark,String title,String message,String action) {
        Dialog<ButtonType> d=new Dialog<>(); style(d,owner,dark); d.setTitle(title);
        Label text=new Label(message); text.setWrapText(true); text.setMaxWidth(Double.MAX_VALUE);
        d.getDialogPane().setContent(content(title,text));
        ButtonType yes=new ButtonType(action,ButtonBar.ButtonData.OK_DONE), no=new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE);
        d.getDialogPane().getButtonTypes().setAll(no,yes);
        // Avoid making a destructive action the initial keyboard default.
        Button positive=(Button)d.getDialogPane().lookupButton(yes), cancel=(Button)d.getDialogPane().lookupButton(no);
        positive.setDefaultButton(false); cancel.setDefaultButton(true);
        positive.getStyleClass().add("primary-button"); cancel.getStyleClass().add("quiet-button");
        d.setOnShown(e -> cancel.requestFocus());
        return d.showAndWait().filter(yes::equals).isPresent();
    }
}
