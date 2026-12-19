package ru.cus.client.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import java.net.URL;

/** Uses original, supplied brand artwork unchanged; never fabricates a replacement mark. */
public final class BrandAssets extends VBox {
    private static final String DIRECTORY="/branding/";
    private final boolean compact;
    private final Image light=load("logo-light.png"), dark=load("logo-dark.png"), common=load("logo.png");
    private final ImageView view=new ImageView();
    private final HBox fallback;
    public BrandAssets(boolean compact,boolean darkTheme){
        this.compact=compact;
        setAlignment(compact?Pos.CENTER_LEFT:Pos.CENTER);
        Label name=new Label("Chingu"), descriptor=new Label("UMPIRE SYSTEM");
        name.getStyleClass().add(compact?"brand":"startup-brand");
        descriptor.getStyleClass().add(compact?"eyebrow":"startup-brand-subtitle");
        VBox wording=new VBox(1,name,descriptor);
        Image icon=load("icon.png");ImageView mark=new ImageView(icon);mark.setPreserveRatio(true);mark.setFitWidth(compact?42:66);mark.setFitHeight(compact?42:66);
        fallback=new HBox(compact?9:13);fallback.setAlignment(compact?Pos.CENTER_LEFT:Pos.CENTER);if(icon!=null)fallback.getChildren().add(mark);fallback.getChildren().add(wording);
        view.setFitWidth(compact?182:300);view.setFitHeight(compact?72:120);
        view.setPreserveRatio(true);view.setSmooth(true);view.setAccessibleText("Chingu Umpire System");
        setDark(darkTheme);
    }
    public void setDark(boolean darkTheme){
        Image image=darkTheme?dark:light;if(image==null)image=common;
        if(image==null){getChildren().setAll(fallback);return;}
        view.setImage(image);getChildren().setAll(view);
    }
    private static Image load(String name){
        URL url=BrandAssets.class.getResource(DIRECTORY+name);if(url==null)return null;
        Image image=new Image(url.toExternalForm(),false);return image.isError()?null:image;
    }
    public static ImageView mark(double size){ImageView icon=new ImageView(load("icon.png"));icon.setFitWidth(size);icon.setFitHeight(size);icon.setPreserveRatio(true);icon.setSmooth(true);return icon;}
    public static void installIcon(Stage stage){Image icon=load("icon.png");if(icon!=null)stage.getIcons().setAll(icon);}
}
