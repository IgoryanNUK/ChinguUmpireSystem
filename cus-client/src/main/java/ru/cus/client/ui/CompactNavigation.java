package ru.cus.client.ui;

import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;
import java.util.*;

/** One sidebar across roles. Icons remain usable when the rail is collapsed. */
public final class CompactNavigation extends VBox {
    private record Caption(String full,Node icon){}
    private final Map<Button,Caption> captions=new LinkedHashMap<>();
    private final List<Node> expandedOnly=new ArrayList<>();
    private final PauseTransition collapse=new PauseTransition(Duration.millis(250));
    private boolean compact;

    public CompactNavigation(){
        super(7);getStyleClass().add("sidebar");
        collapse.setOnFinished(e->{if(!isHover())setCompact(true);});
        setOnMouseEntered(e->{collapse.stop();setCompact(false);});
        setOnMouseExited(e->collapse.playFromStart());
        focusedProperty().addListener((o,a,b)->{if(b)setCompact(false);});
        setCompact(true);
    }
    public void register(Button button,String ignored){
        String full=button.getText();captions.put(button,new Caption(full,icon(full)));
        button.setTooltip(new Tooltip(full));button.setAccessibleText(full);button.setMaxWidth(Double.MAX_VALUE);
        updateButton(button,captions.get(button));
    }
    public void expandedOnly(Node... nodes){for(Node n:nodes){expandedOnly.add(n);n.setVisible(!compact);n.setManaged(!compact);}}
    public boolean compact(){return compact;}
    public void setCompact(boolean value){
        compact=value;double width=value?62:218;
        setMinWidth(width);setPrefWidth(width);setMaxWidth(width);
        setPadding(value?new Insets(12,6,12,6):new Insets(12,10,16,10));
        for(Node n:expandedOnly){n.setVisible(!value);n.setManaged(!value);}
        captions.forEach(this::updateButton);
    }
    private void updateButton(Button b,Caption c){
        b.setText(compact?"":c.full());b.setGraphic(c.icon());b.setGraphicTextGap(10);
        b.setAlignment(compact?Pos.CENTER:Pos.CENTER_LEFT);b.getStyleClass().remove("compact-nav");
        if(compact)b.getStyleClass().add("compact-nav");
    }
    private static Node icon(String name){
        String path=switch(name){
            case "Соревнования" -> "M4 3 H20 V20 H4 Z M8 1 V6 M16 1 V6 M4 9 H20 M8 13 H16 M8 17 H13";
            case "Участники" -> "M12 11 A4 4 0 1 0 12 3 A4 4 0 1 0 12 11 M4 21 V19 A7 7 0 0 1 20 19 V21";
            case "Положение" -> "M5 2 H15 L19 6 V22 H5 Z M15 2 V7 H19 M8 11 H16 M8 15 H16 M8 19 H13";
            case "Категории" -> "M3 3 H10 V10 H3 Z M14 3 H21 V10 H14 Z M3 14 H10 V21 H3 Z M14 14 H21 V21 H14 Z";
            case "Пульки" -> "M3 3 H9 V9 H3 Z M3 15 H9 V21 H3 Z M9 6 H12 V18 H9 M12 12 H21";
            case "Распределение" -> "M3 4 H8 V20 H3 Z M10 4 H15 V20 H10 Z M17 4 H22 V20 H17 Z M5 7 H6 M12 7 H13 M19 7 H20";
            case "Доянги и коды" -> "M3 5 H21 V19 H3 Z M8 8 H16 V16 H8 Z M3 12 H8 M16 12 H21";
            case "Грамоты" -> "M3 4 H21 V18 H16 M8 18 H3 Z M7 8 H17 M7 11 H14 M13 16 A3 3 0 1 1 19 16 A3 3 0 1 1 13 16 M14 19 L14 23 L16 21 L18 23 L18 19";
            case "Результаты" -> "M4 20 V12 H9 V20 M10 20 V4 H15 V20 M16 20 V9 H21 V20 M2 22 H22";
            case "Бой", "Поединок" -> "M7 3 L20 12 L7 21 Z";
            case "Свободный бой" -> "M12 3 V21 M3 12 H21 M5 5 L19 19 M19 5 L5 19";
            case "Очередь боёв" -> "M3 5 H6 M10 5 H21 M3 12 H6 M10 12 H21 M3 19 H6 M10 19 H21";
            case "Табло" -> "M2 3 H22 V17 H2 Z M8 21 H16 M12 17 V21";
            case "К распределению","Назад" -> "M20 12 H4 M10 6 L4 12 L10 18";
            case "Выйти" -> "M10 3 H3 V21 H10 M8 12 H22 M17 7 L22 12 L17 17";
            default -> "M3 4 H21 V20 H3 Z M7 8 H17 M7 12 H17 M7 16 H17";
        };
        SVGPath svg=new SVGPath();svg.setContent(path);svg.getStyleClass().add("nav-icon");svg.setMouseTransparent(true);return svg;
    }
}
