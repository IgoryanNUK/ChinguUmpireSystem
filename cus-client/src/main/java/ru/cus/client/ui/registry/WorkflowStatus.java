package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import static ru.cus.client.ui.registry.RegistryUi.*;

/** Shape and color encode the state; accessible text and tooltip explain it. */
final class WorkflowStatus {
    private WorkflowStatus(){}
    static Label icon(String text,String explanation,String style){
        Label l=label(text,"workflow-indicator");l.getStyleClass().add(style);l.setTooltip(new Tooltip(explanation));l.setAccessibleText(explanation);l.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);return l;
    }
    static Label category(boolean approved,int count,JsonNode bracket){
        if(bracket!=null)return bracket(bracket);
        if(count==1)return icon("!","Одиночка — требуется решение","indicator-warning");
        return approved?icon("✓","Утверждена, ожидает жеребьёвки","indicator-good"):icon("○","Не утверждена","indicator-neutral");
    }
    static Label bracket(JsonNode h){
        String n=t(h,"number"),status=t(h,"status"),description="Пулька №"+n+" · "+BracketCanvas.state(status);
        if(!h.path("currentRevision").asBoolean())return icon("! #"+n,description+" · Устаревший состав","indicator-warning");
        return switch(status){
            case "READY"->icon("#"+n,description,"indicator-accent");
            case "IN_PROGRESS"->icon("▶ #"+n,description,"indicator-accent");
            case "COMPLETED"->icon("✓ #"+n,description,"indicator-good");
            case "SUBMITTED"->icon("✓✓ #"+n,description,"indicator-good");
            case "CANCELLED"->icon("× #"+n,description,"indicator-neutral");
            default->icon("#"+n,description,"indicator-neutral");
        };
    }
}
