package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;
import java.util.prefs.Preferences;
import javafx.scene.control.Label;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;

/** Per-attempt marks retain the 7.8 keys. The summary is only a local list index. */
final class DiplomaMarks {
    private DiplomaMarks(){}
    static Preferences store(UUID event){
        return Preferences.userNodeForPackage(DiplomaPage.class).node("diplomas").node(event.toString());
    }
    static String key(DiplomaData d,DiplomaData.Prize p){
        return UUID.nameUUIDFromBytes((d.id()+"|"+d.signature()+"|"+p).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }
    static int index(Preferences store,DiplomaData d){
        int count=(int)d.prizes().stream().filter(p->store.getBoolean(key(d,p),false)).count();
        String key="printed-"+d.id();
        String value=count==0?"":count+"/"+d.prizes().size();
        if(!value.equals(store.get(key,""))){
            if(count==0)store.remove(key);else store.put(key,value);
        }
        return count;
    }
    static SVGPath printer(){
        var shape=new SVGPath();
        shape.setContent("M3 11 H1 V5 H15 V11 H13 M4 5 V1 H12 V5 M4 9 H12 V15 H4 Z M11 7 H13");
        shape.setFill(Color.TRANSPARENT);shape.setStrokeWidth(1.45);
        shape.setStroke(Color.web("#9270E7"));
        return shape;
    }
    static Label badge(UUID event,JsonNode h){
        if(h==null||!DiplomaData.ready(h)){var empty=new Label();empty.setManaged(false);empty.setVisible(false);return empty;}
        String count=store(event).get("printed-"+h.path("id").asText(),"");
        var l=WorkflowStatus.icon("","Грамоты отправлены с этого ПК · "+count,"indicator-good");
        if(count.isBlank()){l.setManaged(false);l.setVisible(false);return l;}
        String[] parts=count.split("/");
        boolean complete=parts.length==2&&parts[0].equals(parts[1]);
        var icon=printer();
        icon.setStroke(Color.web(complete?"#25A980":"#D79227"));
        l.setGraphic(icon);
        if(!complete)l.setText(count);
        return l;
    }
}
