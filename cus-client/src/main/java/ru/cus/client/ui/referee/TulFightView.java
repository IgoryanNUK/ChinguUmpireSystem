package ru.cus.client.ui.referee;

import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import ru.cus.scoring.FightEngine.Participant;
import java.util.*;
import java.util.function.Consumer;

/** Five flags, no timer or scoring hardware. A result is accepted only with all five votes. */
final class TulFightView extends VBox {
    private final String[] votes=new String[5];
    private final Label totals=new Label("0 : 0");
    private final Button finish=new Button("Сохранить результат");
    TulFightView(Participant red,Participant blue,String context,Consumer<List<String>> submit,Runnable cancel){
        super(13);setAlignment(Pos.TOP_CENTER);setPadding(new javafx.geometry.Insets(15));setMinSize(0,0);
        Label heading=new Label(context+" · Туль");heading.getStyleClass().add("section-title");
        VBox left=participant(blue,"ref-blue"),right=participant(red,"ref-red");HBox corners=new HBox(12,left,right);corners.setAlignment(Pos.CENTER);for(VBox v:List.of(left,right)){HBox.setHgrow(v,Priority.ALWAYS);v.setMaxWidth(Double.MAX_VALUE);v.setMinWidth(0);}
        totals.getStyleClass().add("tul-votes");
        GridPane grid=new GridPane();grid.setHgap(20);grid.setVgap(8);grid.setAlignment(Pos.CENTER);
        Label blueSide=new Label("Синий"),redSide=new Label("Красный");blueSide.getStyleClass().add("ref-blue");redSide.getStyleClass().add("ref-red");grid.add(blueSide,0,0);grid.add(redSide,2,0);
        for(int i=0;i<5;i++){
            int index=i;ToggleGroup group=new ToggleGroup();
            ToggleButton b=flag("BLUE","tul-flag-blue",group),r=flag("RED","tul-flag-red",group);
            b.setAccessibleText("Судья "+(i+1)+": синий");r.setAccessibleText("Судья "+(i+1)+": красный");
            group.selectedToggleProperty().addListener((o,old,now)->{votes[index]=now==null?null:(String)now.getUserData();update();});
            Label judge=new Label("Судья "+(i+1));grid.addRow(i+1,b,judge,r);
        }
        finish.getStyleClass().add("primary-button");finish.setDisable(true);finish.setOnAction(e->{if(Arrays.stream(votes).allMatch(Objects::nonNull))submit.accept(List.copyOf(Arrays.asList(votes)));});
        Button abandon=new Button("Отменить бой");abandon.getStyleClass().add("quiet-button");abandon.setOnAction(e->cancel.run());HBox actions=new HBox(12,abandon,finish);actions.setAlignment(Pos.CENTER);
        getChildren().addAll(heading,corners,totals,grid,actions);
    }
    private static VBox participant(Participant p,String color){Label name=new Label(p.name()),club=new Label(p.club());name.getStyleClass().addAll("section-title",color);name.setWrapText(true);club.setWrapText(true);club.getStyleClass().add("muted");VBox v=new VBox(4,name,club);v.setAlignment(Pos.CENTER);return v;}
    private static ToggleButton flag(String vote,String style,ToggleGroup group){ToggleButton b=new ToggleButton("⚑");b.setUserData(vote);b.setToggleGroup(group);b.getStyleClass().addAll("tul-flag",style);return b;}
    private void update(){long blue=Arrays.stream(votes).filter("BLUE"::equals).count(),red=Arrays.stream(votes).filter("RED"::equals).count();totals.setText(blue+" : "+red);finish.setDisable(blue+red!=5);}
}
