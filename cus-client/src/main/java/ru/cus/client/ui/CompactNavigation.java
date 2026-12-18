package ru.cus.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.VBox;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The same navigation controls in both widths; their actions and selection are preserved. */
public final class CompactNavigation extends VBox {
    private record Caption(String full,String shortText){}
    private final Map<Button,Caption> captions=new LinkedHashMap<>();
    private final List<Node> expandedOnly=new ArrayList<>();
    private final Button toggle=new Button("‹  Свернуть меню");
    private boolean compact;

    public CompactNavigation(){
        super(8);getStyleClass().add("sidebar");
        toggle.getStyleClass().add("nav-button");toggle.setMaxWidth(Double.MAX_VALUE);
        toggle.setOnAction(e->setCompact(!compact));getChildren().add(toggle);
        setCompact(false);
    }
    public void register(Button button,String shortText){
        String full=button.getText();captions.put(button,new Caption(full,shortText));
        button.setTooltip(new Tooltip(full));button.setAccessibleText(full);
        button.setMaxWidth(Double.MAX_VALUE);updateButton(button,captions.get(button));
    }
    public void expandedOnly(Node... nodes){
        for(Node n:nodes){expandedOnly.add(n);n.setVisible(!compact);n.setManaged(!compact);}
    }
    public boolean compact(){return compact;}
    public void setCompact(boolean value){
        compact=value;double width=value?84:208;
        setMinWidth(width);setPrefWidth(width);setMaxWidth(width);
        setPadding(value?new Insets(12,5,12,5):new Insets(12,12,16,12));
        toggle.setText(value?"☰":"‹  Свернуть меню");
        toggle.setAlignment(value?Pos.CENTER:Pos.CENTER_LEFT);
        toggle.setTooltip(new Tooltip(value?"Развернуть меню":"Свернуть меню"));
        toggle.setAccessibleText(value?"Развернуть меню":"Свернуть меню");
        for(Node n:expandedOnly){n.setVisible(!value);n.setManaged(!value);}
        captions.forEach(this::updateButton);
    }
    private void updateButton(Button b,Caption c){
        b.setText(compact?c.shortText():c.full());
        b.setAlignment(compact?Pos.CENTER:Pos.CENTER_LEFT);
        b.getStyleClass().remove("compact-nav");
        if(compact)b.getStyleClass().add("compact-nav");
    }
}
