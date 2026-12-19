package ru.cus.client.ui.referee;

import javafx.animation.AnimationTimer;
import javafx.beans.binding.Bindings;
import javafx.geometry.*;
import javafx.scene.Scene;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import ru.cus.client.ui.BrandAssets;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.stage.*;
import ru.cus.scoring.FightEngine.Snapshot;
import java.util.Objects;

/** Independent audience window. Titles scroll only when longer than their fixed viewport. */
public final class ScoreboardWindow {
    public record Prepared(String caption,String red,String blue,String redClub,String blueClub) {}
    private static final ScoreboardWindow SHARED=new ScoreboardWindow();
    public static ScoreboardWindow shared(){return SHARED;}
    private enum Mode { IDLE, SPARRING, TUL }
    private Mode mode=Mode.IDLE;
    private Snapshot lastSnapshot;
    private Prepared preparing,tul;
    private VBox sparringContent,preparation;
    private Label header;
    private String matName="";
    private String caption="";
    public void mat(String name){matName=name==null?"":name;if(header!=null)header.setText(title());}
    public void boutCaption(String value){caption=value==null?"":value;if(header!=null)header.setText(title());}
    private String title(){return (matName.isBlank()?"Chingu Umpire System":matName)+(caption.isBlank()?"":"   ·   "+caption);}
    public void prepare(Prepared next){if(Objects.equals(preparing,next))return;preparing=next;if(root!=null)render();}
    public void idle(){if(mode==Mode.IDLE&&lastSnapshot==null&&tul==null)return;mode=Mode.IDLE;lastSnapshot=null;tul=null;caption="";if(root!=null)render();}
    public void tul(Prepared current){mode=Mode.TUL;tul=current;lastSnapshot=null;if(root!=null)render();}

    private Stage stage;
    private VBox root;
    private Marquee redName, blueName, redClub, blueClub;
    private Label redScore, blueScore, time, phase, result;
    private final Label[][] judge = new Label[4][2];
    private final VBox[] judgeCards = new VBox[4];
    private final Label[] penalties = new Label[4];
    private AnimationTimer animation;

    public void open(Window owner, Snapshot s) {
        if(s!=null){lastSnapshot=s;mode=Mode.SPARRING;}
        if (stage != null && stage.isShowing()) {if(s!=null)update(s);else render();return;}

        root = new VBox(12); root.getStyleClass().addAll("scoreboard", "dark");
        root.setPadding(new Insets(20));
        sparringContent=new VBox(12);sparringContent.setMinSize(0,0);
        header = new Label(title()); header.getStyleClass().add("sb-header");
        sparringContent.getChildren().add(header);
        redName = new Marquee("sb-name", 40); blueName = new Marquee("sb-name", 40);
        redClub = new Marquee("sb-club", 26); blueClub = new Marquee("sb-club", 26);
        redScore = big("sb-total", "sb-red"); blueScore = big("sb-total", "sb-blue");
        time = big("sb-time"); phase = big("sb-phase"); result = big("sb-result");
        GridPane hero = new GridPane(); hero.setHgap(12); hero.setVgap(0);
        for (double width : new double[]{35,30,35}) { ColumnConstraints c=new ColumnConstraints(); c.setPercentWidth(width); c.setHgrow(Priority.ALWAYS); c.setMinWidth(0); hero.getColumnConstraints().add(c); }
        RowConstraints titles = new RowConstraints(84); RowConstraints values = new RowConstraints(); values.setVgrow(Priority.ALWAYS);
        hero.getRowConstraints().addAll(titles, values);
        VBox redTitles = titles(redName, redClub, "sb-red-card"), blueTitles = titles(blueName, blueClub, "sb-blue-card");
        hero.add(blueTitles,0,0); hero.add(redTitles,2,0);
        StackPane r = new StackPane(redScore), b = new StackPane(blueScore);
        r.getStyleClass().addAll("sb-corner", "sb-red-card"); b.getStyleClass().addAll("sb-corner", "sb-blue-card");
        VBox clock = new VBox(4,phase,time,result); clock.setAlignment(Pos.CENTER);clock.setMinWidth(0);
        for(Label l:new Label[]{redScore,blueScore,time,phase,result}){l.setMinSize(0,0);l.setMaxWidth(Double.MAX_VALUE);l.setWrapText(false);}
        hero.add(b,0,1); hero.add(clock,1,0,1,2); hero.add(r,2,1);
        VBox.setVgrow(hero, Priority.ALWAYS); sparringContent.getChildren().add(hero);
        redScore.styleProperty().bind(Bindings.createStringBinding(()->"-fx-font-size: "+Math.max(58,Math.min(hero.getHeight()*.49,hero.getWidth()*.15))+"px;",hero.heightProperty(),hero.widthProperty()));
        blueScore.styleProperty().bind(redScore.styleProperty());
        time.styleProperty().bind(Bindings.createStringBinding(()->"-fx-font-size: "+Math.max(32,Math.min(hero.getHeight()*.21,hero.getWidth()*.085))+"px;",hero.heightProperty(),hero.widthProperty()));
        GridPane pen = new GridPane(); pen.setHgap(24); pen.setVgap(5); pen.setAlignment(Pos.CENTER);
        pen.setMaxWidth(Double.MAX_VALUE);
        for(double w:new double[]{35,30,35}){ColumnConstraints c=new ColumnConstraints();c.setPercentWidth(w);c.setHalignment(HPos.CENTER);pen.getColumnConstraints().add(c);}
        pen.getStyleClass().add("sb-pen-panel");
        for(int i=0;i<2;i++) {
            penalties[i*2]=big("sb-pen","sb-red"); penalties[i*2+1]=big("sb-pen","sb-blue");
            Label caption=big("sb-pen-label");caption.setText(i==0?"Замечания":"Предупреждения");
            pen.addRow(i,penalties[i*2+1],caption,penalties[i*2]);
        }
        sparringContent.getChildren().add(pen);
        GridPane topJudges = judgeRow(), bottomJudges = judgeRow();
        for(int i=0;i<4;i++) {
            judge[i][0]=big("sb-judge-score","sb-red"); judge[i][1]=big("sb-judge-score","sb-blue");
            Label number=big("sb-judge-number");number.setText("Судья "+(i+1));
            Label separator=big("sb-judge-separator");separator.setText(":");
            for(Label value:judge[i]) {value.setMinWidth(64);value.setPrefWidth(80);value.setMaxWidth(110);}
            HBox judgeValues=new HBox(6,judge[i][1],separator,judge[i][0]);judgeValues.setAlignment(Pos.CENTER);
            VBox card=new VBox(1,number,judgeValues);card.setAlignment(Pos.CENTER);card.getStyleClass().add("sb-judge");
            judgeCards[i]=card;card.setMaxWidth(350);
            (i<2?topJudges:bottomJudges).add(card,(i==0||i==3)?1:0,0);
            GridPane.setHalignment(card,HPos.CENTER);
        }
        sparringContent.getChildren().add(1,topJudges);sparringContent.getChildren().add(bottomJudges);
        Scene scene = new Scene(root,1100,720);
        for(String css : new String[]{"theme.css","components.css","referee.css"}) scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/styles/"+css)).toExternalForm());
        stage=new Stage(); stage.setTitle("Chingu Umpire System — Табло");BrandAssets.installIcon(stage); stage.setScene(scene);stage.setMinWidth(720);stage.setMinHeight(500);
        Screen main = owner==null?Screen.getPrimary():Screen.getScreensForRectangle(owner.getX(),owner.getY(),Math.max(1,owner.getWidth()),Math.max(1,owner.getHeight())).stream().findFirst().orElse(Screen.getPrimary());
        Screen external=Screen.getScreens().stream().filter(screen->!screen.equals(main)).findFirst().orElse(null);
        if(external!=null){Rectangle2D bounds=external.getBounds();stage.setX(bounds.getMinX()+20);stage.setY(bounds.getMinY()+20);stage.setWidth(bounds.getWidth()-40);stage.setHeight(bounds.getHeight()-40);}
        stage.setFullScreenExitHint("");
        scene.setOnKeyPressed(e->{if(e.getCode()==javafx.scene.input.KeyCode.F11){stage.setFullScreen(!stage.isFullScreen());e.consume();}});
        animation=new AnimationTimer(){@Override public void handle(long now){redName.animate(now);blueName.animate(now);redClub.animate(now);blueClub.animate(now);}};
        stage.setOnHidden(e->animation.stop());render();if(lastSnapshot!=null)update(lastSnapshot);stage.show();if(external!=null)stage.setFullScreen(true);animation.start();
        // On one display do not cover the operator's main window at launch.
        if(external==null&&owner!=null){if(owner instanceof Stage operator)operator.toFront();owner.requestFocus();}
    }
    private GridPane judgeRow(){
        GridPane row=new GridPane();row.setHgap(12);
        for(int i=0;i<2;i++){ColumnConstraints c=new ColumnConstraints();c.setPercentWidth(50);row.getColumnConstraints().add(c);}
        return row;
    }
    private VBox titles(Marquee a, Marquee b, String style){VBox v=new VBox(0,a,b);v.setAlignment(Pos.CENTER);v.getStyleClass().addAll("sb-titles",style);v.setMinWidth(0);return v;}
    private static Label big(String... styles){Label l=new Label();l.getStyleClass().addAll(styles);l.setAlignment(Pos.CENTER);return l;}
    public void update(Snapshot s){
        if(s==null)return;lastSnapshot=s;
        if(mode!=Mode.SPARRING){mode=Mode.SPARRING;if(root!=null)render();}
        if(stage==null||root==null)return;
        redName.setText(s.red().name());blueName.setText(s.blue().name());redClub.setText(s.red().club());blueClub.setText(s.blue().club());
        redScore.setText(""+s.redVotes());blueScore.setText(""+s.blueVotes());time.setText(RefereeView.format(s.remaining()));phase.setText(RefereeView.phase(s));
        result.setText(s.finished()?RefereeView.resultText(s):(!s.running()&&s.started()&&s.remaining()>0?"Пауза":""));
        penalties[0].setText(""+s.redRemarks());penalties[1].setText(""+s.blueRemarks());penalties[2].setText(""+s.redWarnings());penalties[3].setText(""+s.blueWarnings());
        for(int i=0;i<4;i++){var j=s.judges().get(i);judge[i][0].setText(""+j.red());judge[i][1].setText(""+j.blue());
            lead(judgeCards[i],"sb-lead-red",j.red()>j.blue());lead(judgeCards[i],"sb-lead-blue",j.blue()>j.red());}
    }
    private static void lead(VBox card,String css,boolean active){if(active&&!card.getStyleClass().contains(css))card.getStyleClass().add(css);else if(!active)card.getStyleClass().remove(css);}
    public void close(){if(stage!=null)stage.close();}
    private void render(){
        if(root==null)return;
        header.setText(title());
        Node main;
        if(mode==Mode.SPARRING)main=sparringContent;
        else if(mode==Mode.TUL&&tul!=null){VBox content=new VBox(18);content.setAlignment(Pos.CENTER);content.getChildren().addAll(bigText(tul.caption(),"sb-current-caption"),fighters(tul,true));VBox.setVgrow(content.getChildren().getLast(),Priority.ALWAYS);main=content;}
        else if(preparing!=null){VBox content=new VBox(25,bigText("Готовятся","sb-current-caption"),bigText(preparing.caption(),"sb-next-caption"),fighters(preparing,true));content.setAlignment(Pos.CENTER);VBox.setVgrow(content.getChildren().getLast(),Priority.ALWAYS);main=content;}
        else {VBox brand=new VBox(18,BrandAssets.mark(150),bigText("Chingu Umpire System","sb-brand-name"));brand.setAlignment(Pos.CENTER);main=brand;}
        if(main instanceof Region region){region.setMinSize(0,0);region.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);}
        VBox.setVgrow(main,Priority.ALWAYS);root.getChildren().setAll(main);
        if(mode!=Mode.IDLE&&preparing!=null){preparation=new VBox(6,bigText("Готовятся · "+preparing.caption(),"sb-next-caption"),fighters(preparing,false));preparation.getStyleClass().add("sb-next");root.getChildren().add(preparation);}
    }
    private static Label bigText(String value,String css){Label l=new Label(value);l.getStyleClass().add(css);l.setWrapText(true);l.setMaxWidth(Double.MAX_VALUE);l.setAlignment(Pos.CENTER);return l;}
    private static HBox fighters(Prepared p,boolean large){
        VBox blue=athleteCard(p.blue(),p.blueClub(),"sb-blue-card",large),red=athleteCard(p.red(),p.redClub(),"sb-red-card",large);
        HBox line=new HBox(14,blue,red);line.setAlignment(Pos.CENTER);for(VBox v:new VBox[]{blue,red}){HBox.setHgrow(v,Priority.ALWAYS);v.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);v.setMinWidth(0);v.prefWidthProperty().bind(line.widthProperty().divide(2).subtract(7));}return line;
    }
    private static VBox athleteCard(String name,String club,String css,boolean large){
        Label athlete=bigText(name,large?"sb-tul-name":"sb-next-name"),team=bigText(club,large?"sb-tul-club":"sb-next-club");
        VBox box=new VBox(6,athlete,team);box.setAlignment(Pos.CENTER);box.setPadding(new Insets(large?25:8));box.getStyleClass().addAll("sb-corner",css);return box;
    }
    private static final class Marquee extends Pane {
        private final Text first=new Text(), second=new Text(); private long origin;
        Marquee(String style,double height){
            setMinWidth(0);setMaxWidth(Double.MAX_VALUE);setMinHeight(height);setPrefHeight(height);setMaxHeight(height);
            first.getStyleClass().add(style);second.getStyleClass().add(style);first.setManaged(false);second.setManaged(false);
            getChildren().addAll(first,second);Rectangle clip=new Rectangle();clip.widthProperty().bind(widthProperty());clip.heightProperty().bind(heightProperty());setClip(clip);
        }
        void setText(String value){if(!first.getText().equals(value)){first.setText(value);second.setText(value);origin=0;requestLayout();}}
        @Override protected void layoutChildren(){place(0);}
        void animate(long now){if(origin==0)origin=now;double elapsed=Math.max(0,(now-origin)/1e9-1.4);place(elapsed);}
        private void place(double elapsed){double w=first.getLayoutBounds().getWidth(), h=first.getLayoutBounds().getHeight();double y=(getHeight()-h)/2+first.getBaselineOffset();
            first.setY(y);second.setY(y);if(w<=getWidth()){first.setX((getWidth()-w)/2);second.setVisible(false);}else{double gap=72,offset=(elapsed*48)%(w+gap);first.setX(-offset);second.setX(w+gap-offset);second.setVisible(true);}}
    }
}
