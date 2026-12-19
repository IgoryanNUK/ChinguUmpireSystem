package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Polyline;
import java.util.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.CategoryForms.uuid;
import static ru.cus.client.ui.registry.WorkflowUi.*;

/** Draw only the selected server graph. Execution order never changes its topology. */
final class BracketCanvas {
    static String state(String s){return switch(s){case "READY"->"Готова";case "IN_PROGRESS"->"В процессе";case "COMPLETED"->"Завершена";case "SUBMITTED"->"Сдана";case "CANCELLED"->"Отменена";case "WAITING"->"Ожидает соперников";case "BYE"->"Проход без боя";default->s;};}
    static String format(JsonNode b){return t(b,"format").equals("ROUND")?"Круговая":"Олимпийская";}
    static String title(JsonNode b){return "№"+t(b,"number")+" · "+t(b,"categoryName");}
    static Map<String,JsonNode> athletes(JsonNode detail){Map<String,JsonNode> a=new HashMap<>();detail.path("slots").forEach(s->{if(!t(s,"entryId").isBlank())a.put(t(s,"entryId"),s.path("athlete"));});return a;}
    static String athlete(Map<String,JsonNode> a,String entry){return a.containsKey(entry)?fio(a.get(entry)):"—";}
    static String corner(JsonNode m,String side,Map<String,JsonNode> a){
        String entry=t(m,side+"EntryId");if(!entry.isBlank())return athlete(a,entry);
        JsonNode src=m.path(side+"Source");if(src.path("matchNumber").isIntegralNumber())return (t(src,"outcome").equals("LOSER")?"Проигравший":"Победитель")+" боя №"+t(src,"matchNumber");
        return "—";
    }
    /** Operations are server requests; this component never changes the graph locally. */
    static final class Editor {
        final java.util.function.BiConsumer<UUID,UUID> swap;
        final java.util.function.Consumer<UUID> corners;
        final java.util.function.Consumer<JsonNode> fight,repeat,correct;
        final Map<UUID,List<VBox>> rows=new HashMap<>();
        java.util.function.Consumer<UUID> markNext;
        UUID nextMatch;
        UUID selected;
        Editor(java.util.function.BiConsumer<UUID,UUID> swap,java.util.function.Consumer<UUID> corners,java.util.function.Consumer<JsonNode> fight){this(swap,corners,fight,null,null);}
        Editor(java.util.function.BiConsumer<UUID,UUID> swap,java.util.function.Consumer<UUID> corners,java.util.function.Consumer<JsonNode> fight,java.util.function.Consumer<JsonNode> repeat){this(swap,corners,fight,repeat,null);}
        Editor(java.util.function.BiConsumer<UUID,UUID> swap,java.util.function.Consumer<UUID> corners,java.util.function.Consumer<JsonNode> fight,java.util.function.Consumer<JsonNode> repeat,java.util.function.Consumer<JsonNode> correct){this.swap=swap;this.corners=corners;this.fight=fight;this.repeat=repeat;this.correct=correct;}
        void pick(UUID entry){
            if(selected==null){selected=entry;highlight();return;}
            UUID old=selected;selected=null;highlight();if(!old.equals(entry))swap.accept(old,entry);
        }
        void highlight(){rows.forEach((key,nodes)->nodes.forEach(n->{n.getStyleClass().remove("slot-selected");if(key.equals(selected))n.getStyleClass().add("slot-selected");}));}
        void attach(VBox box,UUID entry){
            if(swap==null||entry==null)return;rows.computeIfAbsent(entry,k->new ArrayList<>()).add(box);
            box.getStyleClass().add("editable-corner");box.setFocusTraversable(true);
            box.setOnMouseClicked(e->{if(e.getButton()==javafx.scene.input.MouseButton.PRIMARY){pick(entry);e.consume();}});
            box.setOnKeyPressed(e->{if(e.getCode()==javafx.scene.input.KeyCode.ENTER||e.getCode()==javafx.scene.input.KeyCode.SPACE){pick(entry);e.consume();}});
            box.setOnDragDetected(e->{var db=box.startDragAndDrop(javafx.scene.input.TransferMode.MOVE);var c=new javafx.scene.input.ClipboardContent();c.putString("swap:"+entry);db.setContent(c);e.consume();});
            box.setOnDragOver(e->{String v=e.getDragboard().getString();if(v!=null&&v.startsWith("swap:")&&!v.equals("swap:"+entry)){e.acceptTransferModes(javafx.scene.input.TransferMode.MOVE);if(!box.getStyleClass().contains("drop-target"))box.getStyleClass().add("drop-target");}e.consume();});
            box.setOnDragExited(e->box.getStyleClass().remove("drop-target"));
            box.setOnDragDropped(e->{String v=e.getDragboard().getString();boolean ok=v!=null&&v.startsWith("swap:")&&!v.equals("swap:"+entry);box.getStyleClass().remove("drop-target");e.setDropCompleted(ok);e.consume();if(ok){UUID other=UUID.fromString(v.substring(5));selected=null;highlight();javafx.application.Platform.runLater(()->swap.accept(other,entry));}});
        }
    }
    private static VBox cornerBox(JsonNode m,String side,Map<String,JsonNode> a,Editor editor){
        String entry=t(m,side+"EntryId"),outcome=t(m.path("result"),"outcome");boolean winner=(side.equals("red")&&outcome.equals("RED_WIN"))||(side.equals("blue")&&outcome.equals("BLUE_WIN"));
        Label n=label((winner?"✓ ":"")+corner(m,side,a),"work-item-title");n.setMinWidth(0);n.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(n,Priority.ALWAYS);
        JsonNode person=a.get(entry);String extra=person==null?"":t(person,"clubName")+" · "+t(person,"coachName");
        n.setTooltip(new Tooltip(n.getText()+(extra.isBlank()?"":"\n"+extra)));
        String score=t(m.path("result"),side+"Score");Label points=label(score,"work-count");HBox line=row(n,points);line.setMinWidth(0);
        VBox box=new VBox(1,line);box.setMinWidth(0);box.getStyleClass().add(side.equals("red")?"corner-red":"corner-blue");
        if(person!=null){Label club=label(extra,"bracket-club");club.setMinWidth(0);club.setMaxWidth(Double.MAX_VALUE);club.setTooltip(n.getTooltip());box.getChildren().add(club);}
        if(editor!=null)editor.attach(box,uuid(m,side+"EntryId"));
        return box;
    }
    private static Button mini(String title,Runnable action){Button b=new Button(title);b.getStyleClass().addAll("quiet-button","bracket-mini");b.setMinHeight(22);b.setPrefHeight(22);b.setMaxHeight(22);b.setMinWidth(24);b.setOnAction(e->action.run());return b;}
    static VBox match(JsonNode m,Map<String,JsonNode> a){return match(m,a,null);}
    static VBox match(JsonNode m,Map<String,JsonNode> a,Editor editor){
        Label heading=label(("BRONZE".equals(t(m,"stage"))?"За бронзу · ":"")+"№"+t(m,"number"),"muted");
        Label status=WorkflowStatus.match(m);
        HBox top=row(heading,space(),status);
        if(editor!=null&&editor.markNext!=null&&"READY".equals(t(m,"status"))){top.getChildren().add(nextStar(m,editor.nextMatch,editor.markNext));}
        if(editor!=null&&editor.corners!=null){Button swap=mini("⇄",()->editor.corners.accept(id(m)));swap.setTooltip(new Tooltip("Поменять красный и синий углы этого боя"));top.getChildren().add(swap);}
        if(editor!=null&&editor.fight!=null&&List.of("READY","IN_PROGRESS").contains(t(m,"status"))){Button open=mini(t(m,"status").equals("IN_PROGRESS")?"Открыть":"Бой",()->editor.fight.accept(m));top.getChildren().add(open);}
        if(editor!=null&&editor.repeat!=null&&canRepeat(m)){Button repeat=mini("↻",()->editor.repeat.accept(m));repeat.setTooltip(new Tooltip("Провести бой повторно"));top.getChildren().add(repeat);}
        if(editor!=null&&editor.correct!=null&&canCorrect(m)){Button correct=mini("✎",()->editor.correct.accept(m));correct.setTooltip(new Tooltip("Исправить результат"));top.getChildren().add(correct);}
        VBox v=new VBox(2,top,cornerBox(m,"red",a,editor),cornerBox(m,"blue",a,editor));
        v.getStyleClass().add("bracket-node");v.setMinWidth(0);return v;
    }
    static Button nextStar(JsonNode m,UUID marked,java.util.function.Consumer<UUID> action){
        UUID key=id(m);boolean selected=key.equals(marked);
        Button star=mini(selected?"★":"☆",()->action.accept(selected?null:key));
        star.getStyleClass().add("next-star");if(selected)star.getStyleClass().add("marked");
        star.setTooltip(new Tooltip(selected?"Снять отметку следующего боя":"Отметить следующим боем на доянге"));
        star.setAccessibleText(star.getTooltip().getText());return star;
    }
    static boolean canRepeat(JsonNode m){return m!=null&&("IN_PROGRESS".equals(t(m,"status"))||"COMPLETED".equals(t(m,"status"))&&!t(m,"acceptedAttemptId").isBlank());}
    static boolean canCorrect(JsonNode m){return m!=null&&"COMPLETED".equals(t(m,"status"))&&!t(m,"acceptedAttemptId").isBlank();}
    static final class Viewport {double zoom=1,h,v;boolean initialized;}
    static Node olympic(JsonNode detail){return olympic(detail,null,new Viewport());}
    static Node olympic(JsonNode detail,Editor editor){return olympic(detail,editor,new Viewport());}
    static Node olympic(JsonNode detail,Editor editor,Viewport saved){
        var matches=ru.cus.client.api.CategoryClient.nodes(detail.path("matches")).stream().filter(m->!List.of("BYE","CANCELLED").contains(t(m,"status"))).toList();
        var athletes=athletes(detail);
        Pane canvas=new Pane();Map<Integer,Point2D> pos=new HashMap<>();Map<Integer,JsonNode> byId=new HashMap<>();
        final double w=260,h=116,dx=288,dy=128;
        matches.forEach(m->byId.put(m.path("number").asInt(),m));
        int maxRound=matches.stream().filter(m->"MAIN".equals(t(m,"stage"))).mapToInt(m->m.path("roundNumber").asInt(1)).max().orElse(1);
        class Layout {
            int leaf;
            double place(JsonNode m){
                int num=m.path("number").asInt();if(pos.containsKey(num))return pos.get(num).getY();
                List<Double> children=new ArrayList<>();
                for(String side:List.of("red","blue")){JsonNode child=byId.get(m.path(side+"Source").path("matchNumber").asInt());if(child!=null&&"MAIN".equals(t(child,"stage")))children.add(place(child));}
                double y=children.isEmpty()?32+leaf++*dy:children.stream().mapToDouble(Double::doubleValue).average().orElse(32);
                pos.put(num,new Point2D(8+(m.path("roundNumber").asInt(1)-1)*dx,y));return y;
            }
        }
        Layout layout=new Layout();
        matches.stream().filter(m->"MAIN".equals(t(m,"stage"))).sorted(Comparator.comparingInt((JsonNode m)->m.path("roundNumber").asInt()).reversed()).forEach(layout::place);
        double bottom=pos.values().stream().mapToDouble(Point2D::getY).max().orElse(32)+h;
        for(var m:matches)if("BRONZE".equals(t(m,"stage"))){pos.put(m.path("number").asInt(),new Point2D(8+(maxRound-1)*dx,bottom+16));bottom+=h+16;}
        for(int r=1;r<=maxRound;r++){Label title=label(r==maxRound?"Финал":r==maxRound-1?"Полуфиналы":r==maxRound-2?"Четвертьфиналы":"Раунд "+r,"muted");title.relocate(8+(r-1)*dx,5);canvas.getChildren().add(title);}
        for(var m:matches){Point2D to=pos.get(m.path("number").asInt());if(to==null||"BRONZE".equals(t(m,"stage")))continue;
            for(String side:List.of("red","blue")){Point2D from=pos.get(m.path(side+"Source").path("matchNumber").asInt());if(from==null)continue;double fx=from.getX()+w,fy=from.getY()+h/2,tx=to.getX(),ty=to.getY()+(side.equals("red")?47:81),mid=(fx+tx)/2;Polyline line=new Polyline(fx,fy,mid,fy,mid,ty,tx,ty);line.getStyleClass().add("bracket-link");canvas.getChildren().add(line);}
        }
        for(var m:matches){Point2D to=pos.get(m.path("number").asInt());if(to==null)continue;VBox node=match(m,athletes,editor);node.setPrefSize(w,h);node.setMinSize(w,h);node.setMaxSize(w,h);node.relocate(to.getX(),to.getY());canvas.getChildren().add(node);}
        canvas.setPrefSize(16+(maxRound-1)*dx+w,bottom+10);canvas.setMinSize(Region.USE_PREF_SIZE,Region.USE_PREF_SIZE);canvas.setMaxSize(Region.USE_PREF_SIZE,Region.USE_PREF_SIZE);
        javafx.scene.transform.Scale scale=new javafx.scene.transform.Scale(1,1,0,0);canvas.getTransforms().add(scale);
        ScrollPane scroll=new ScrollPane(new javafx.scene.Group(canvas));scroll.setPannable(true);scroll.getStyleClass().add("work-scroll");
        Slider zoom=new Slider(.15,1.35,1);zoom.setPrefWidth(104);scale.xProperty().bind(zoom.valueProperty());scale.yProperty().bind(zoom.valueProperty());
        Runnable fit=()->{double width=scroll.getViewportBounds().getWidth(),height=scroll.getViewportBounds().getHeight();if(width>0&&height>0){zoom.setValue(Math.max(.15,Math.min(1,Math.min(width/canvas.getPrefWidth(),height/canvas.getPrefHeight()))));scroll.setHvalue(0);scroll.setVvalue(0);}};
        boolean[] initial={true},tracking={false};scroll.viewportBoundsProperty().addListener((o,a,b)->{if(initial[0]&&b.getWidth()>0&&b.getHeight()>0){initial[0]=false;javafx.application.Platform.runLater(()->{if(saved.initialized){zoom.setValue(saved.zoom);scroll.setHvalue(saved.h);scroll.setVvalue(saved.v);}else{fit.run();if(zoom.getValue()<.88)zoom.setValue(Math.max(.72,Math.min(1,scroll.getViewportBounds().getWidth()/canvas.getPrefWidth())));}tracking[0]=true;saved.initialized=true;saved.zoom=zoom.getValue();});}});
        zoom.valueProperty().addListener((o,a,b)->{if(tracking[0])saved.zoom=b.doubleValue();});scroll.hvalueProperty().addListener((o,a,b)->{if(tracking[0])saved.h=b.doubleValue();});scroll.vvalueProperty().addListener((o,a,b)->{if(tracking[0])saved.v=b.doubleValue();});
        Label hint=label(editor!=null&&editor.swap!=null?"Перетащите спортсмена или выберите двоих":"", "muted");hint.setMinWidth(0);hint.setMaxWidth(Double.MAX_VALUE);
        FlowPane tools=new FlowPane(6,4,zoom,button("100%",false,()->{zoom.setValue(1);scroll.setHvalue(0);scroll.setVvalue(0);}),button("Целиком",false,fit),hint);tools.getStyleClass().add("graph-tools");
        VBox v=new VBox(3,tools,scroll);v.setMinSize(0,0);VBox.setVgrow(scroll,Priority.ALWAYS);return v;
    }
    static Node round(JsonNode detail,JsonNode results){return round(detail,results,null);}
    static Node round(JsonNode detail,JsonNode results,Editor editor){
        var a=athletes(detail);var matches=ru.cus.client.api.CategoryClient.nodes(detail.path("matches")).stream().sorted(Comparator.comparingInt(m->m.path("executionOrder").asInt())).toList();
        FlowPane pairs=new FlowPane(8,8);matches.stream().filter(m->!List.of("BYE","CANCELLED").contains(t(m,"status"))).forEach(m->{VBox card=match(m,a,editor);card.setPrefWidth(268);card.setMaxWidth(268);pairs.getChildren().add(card);});
        GridPane grid=new GridPane();grid.setHgap(8);grid.setVgap(8);
        var slots=ru.cus.client.api.CategoryClient.nodes(detail.path("slots"));List<String> ids=slots.stream().map(s->t(s,"entryId")).filter(s->!s.isBlank()).toList();
        Map<String,JsonNode> standings=new HashMap<>();results.path("standings").forEach(n->standings.put(t(n,"entryId"),n));
        grid.add(label("Спортсмен","muted"),0,0);for(int i=0;i<ids.size();i++)grid.add(label("#"+(i+1),"muted"),i+1,0);int c=ids.size()+1;grid.add(label("Очки","muted"),c,0);grid.add(label("Голоса","muted"),c+1,0);grid.add(label("Место","muted"),c+2,0);
        for(int i=0;i<ids.size();i++){String e=ids.get(i);grid.add(wrap("#"+(i+1)+" "+athlete(a,e),"work-item-title"),0,i+1);for(int j=0;j<ids.size();j++){String f=ids.get(j);String score=i==j?"—":"…";
                for(JsonNode m:matches){if(!"MAIN".equals(t(m,"stage")))continue;String r=t(m,"redEntryId"),b=t(m,"blueEntryId");boolean red=e.equals(r)&&f.equals(b),blue=e.equals(b)&&f.equals(r);if(red||blue){var res=m.path("result");if(res.isObject())score=res.path("fought").asBoolean()?t(res,red?"redScore":"blueScore")+":"+t(res,red?"blueScore":"redScore"):"Тех.";break;}}
                grid.add(label(score,"work-matrix"),j+1,i+1);}
            var st=standings.get(e);grid.add(label(st==null?"—":t(st,"points"),"work-matrix"),c,i+1);grid.add(label(st==null?"—":t(st,"votes"),"work-matrix"),c+1,i+1);grid.add(label(st==null||st.path("tied").asBoolean()||!results.path("mainComplete").asBoolean()?"—":t(st,"place"),"work-matrix"),c+2,i+1);}
        VBox matrix=surface(label("Круговой зачёт","section-title"),grid,wrap("Счёт в ячейке — со стороны спортсмена строки. … — бой ещё не проведён.","muted"));
        if(results.path("unresolvedTies").size()>0)matrix.getChildren().add(wrap("Есть неразрешённое равенство; места определяет сервер.","work-warning"));
        ScrollPane matrixScroll=new ScrollPane(matrix);matrixScroll.setFitToWidth(true);matrixScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);matrixScroll.setPrefViewportHeight(260);
        VBox layout=new VBox(10,pairs,matrixScroll);if(editor!=null&&editor.swap!=null)layout.getChildren().addFirst(label("Перетащите спортсмена или выберите двоих","muted"));
        ScrollPane outer=scroll(layout);outer.viewportBoundsProperty().addListener((o,x,y)->pairs.setPrefWrapLength(Math.max(268,y.getWidth()-18)));return outer;
    }
}
