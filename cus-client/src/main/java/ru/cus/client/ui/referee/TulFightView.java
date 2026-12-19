package ru.cus.client.ui.referee;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import ru.cus.scoring.FightEngine.Participant;
import java.util.function.BiConsumer;

/** Same corner composition as sparring, only the total of five votes is entered. */
final class TulFightView extends VBox {
    private final Label blueTotal=new Label("—"),redTotal=new Label("—");
    private final Button finish=new Button("Сохранить результат");
    private int blue=-1,red=-1;
    TulFightView(Participant redAthlete,Participant blueAthlete,String context,BiConsumer<Integer,Integer> submit,Runnable cancel){
        super(14);setPadding(new Insets(12));setMinSize(0,0);setAlignment(Pos.TOP_CENTER);
        Label heading=label(context,"section-title");heading.setWrapText(true);heading.setAlignment(Pos.CENTER);
        VBox left=corner(redAthlete,redTotal,"ref-red-panel",true),right=corner(blueAthlete,blueTotal,"ref-blue-panel",false);
        Label scoreHeading=label("Итоговый счёт","ref-phase");
        GridPane options=new GridPane();options.setHgap(7);options.setVgap(7);options.setAlignment(Pos.CENTER);
        ToggleGroup group=new ToggleGroup();
        for(int i=0;i<3;i++){
            int r=5-i,b=i;
            options.add(choice(r,b,group,"ref-red"),0,i);
            options.add(choice(b,r,group,"ref-blue"),1,i);
        }
        group.selectedToggleProperty().addListener((o,old,next)->{
            if(next==null){blue=red=-1;blueTotal.setText("—");redTotal.setText("—");finish.setDisable(true);return;}
            int[] n=(int[])next.getUserData();red=n[0];blue=n[1];blueTotal.setText(""+blue);redTotal.setText(""+red);finish.setDisable(false);
        });
        VBox control=new VBox(12,scoreHeading,options);control.setAlignment(Pos.CENTER);control.getStyleClass().add("ref-clock");control.setMinWidth(0);
        GridPane hero=new GridPane();hero.setHgap(12);hero.setMinSize(0,0);
        for(double w:new double[]{35,30,35}){ColumnConstraints col=new ColumnConstraints();col.setPercentWidth(w);col.setMinWidth(0);col.setHgrow(Priority.ALWAYS);hero.getColumnConstraints().add(col);}
        RowConstraints height=new RowConstraints();height.setVgrow(Priority.ALWAYS);hero.getRowConstraints().add(height);
        hero.addRow(0,left,control,right);VBox.setVgrow(hero,Priority.ALWAYS);
        finish.getStyleClass().add("primary-button");finish.setDisable(true);finish.setOnAction(e->{if(red>=0&&blue>=0)submit.accept(red,blue);});
        Button abandon=new Button("Отменить бой");abandon.getStyleClass().add("quiet-button");abandon.setOnAction(e->cancel.run());
        HBox actions=new HBox(12,abandon,finish);actions.setAlignment(Pos.CENTER_RIGHT);
        VBox layout=new VBox(14,heading,hero,actions);layout.setMinHeight(330);VBox.setVgrow(hero,Priority.ALWAYS);
        ScrollPane scroll=new ScrollPane(layout);scroll.setFitToWidth(true);scroll.setFitToHeight(true);scroll.getStyleClass().add("ref-match-scroll");VBox.setVgrow(scroll,Priority.ALWAYS);
        getChildren().add(scroll);
    }
    private static VBox corner(Participant p,Label score,String css,boolean red){
        MarqueeText name=new MarqueeText(p.name(),22,true,red?"tul-marquee-red":"tul-marquee-blue"),club=new MarqueeText(p.club(),15,false,"tul-marquee-club");
        score.getStyleClass().addAll("ref-total",red?"ref-red":"ref-blue","tul-total");
        StackPane number=new StackPane(score);number.setMinHeight(105);VBox.setVgrow(number,Priority.ALWAYS);
        VBox v=new VBox(5,name,club,number);v.setAlignment(Pos.TOP_CENTER);v.getStyleClass().addAll("ref-corner",css);v.setMinWidth(0);v.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);return v;
    }
    private static ToggleButton choice(int red,int blue,ToggleGroup group,String css){
        ToggleButton b=new ToggleButton(red+" : "+blue);b.getStyleClass().addAll("tul-result-option",css);b.setUserData(new int[]{red,blue});b.setToggleGroup(group);b.setAccessibleText("Красный "+red+", синий "+blue);b.setMaxWidth(Double.MAX_VALUE);GridPane.setHgrow(b,Priority.ALWAYS);return b;
    }
    private static Label label(String text,String... css){Label l=new Label(text);l.getStyleClass().addAll(css);return l;}
}
