package ru.cus.client.ui.referee;

import javafx.beans.binding.Bindings;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.geometry.*;
import javafx.scene.Scene;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.stage.*;
import ru.cus.client.ui.BrandAssets;
import ru.cus.scoring.FightEngine.Snapshot;
import java.util.List;
import java.util.Objects;

/** Audience-only display: readable at a distance, scaled to the actual display. */
public final class ScoreboardWindow {
    public record Prepared(String caption,String red,String blue,String redClub,String blueClub) {}
    private static final ScoreboardWindow SHARED=new ScoreboardWindow();
    public static ScoreboardWindow shared(){return SHARED;}
    private enum Mode { IDLE, SPARRING, TUL }
    private Mode mode=Mode.IDLE;
    private Snapshot lastSnapshot;
    private List<Prepared> preparing=List.of();
    private Prepared tul;
    private VBox sparringContent;
    private Label header;
    private final StringProperty matName=new SimpleStringProperty("");
    private String caption="";
    public void mat(String name){matName.set(name==null?"":name);}
    public void boutCaption(String value){caption=value==null?"":value;if(header!=null)header.setText(title());}
    private String title(){return caption.isBlank()?"Массоги":caption;}
    public void prepare(List<Prepared> next){
        List<Prepared> copy=next==null||next.isEmpty()?List.of():List.of(next.getFirst());
        if(Objects.equals(preparing,copy))return;preparing=copy;
        // Never announce preparation during active sparring, and don't disturb
        // timer/score layout on a queue poll.
        if(root!=null&&mode!=Mode.SPARRING)render();
    }
    public void idle(){if(mode==Mode.IDLE&&lastSnapshot==null&&tul==null)return;mode=Mode.IDLE;lastSnapshot=null;tul=null;caption="";if(root!=null)render();}
    public void tul(Prepared current){mode=Mode.TUL;tul=current;lastSnapshot=null;if(root!=null)render();}

    private Stage stage;
    private VBox root;
    private MarqueeText redName,blueName,redClub,blueClub;
    private Label redScore,blueScore,time,phase,result;
    private StackPane redNumber,blueNumber;
    private final Label[][] judge=new Label[4][2];
    private final VBox[] judgeCards=new VBox[4];
    private final Label[] penalties=new Label[4];

    public void open(Window owner,Snapshot s){
        if(s!=null){lastSnapshot=s;mode=Mode.SPARRING;}
        if(stage!=null&&stage.isShowing()){render();if(s!=null)update(s);stage.toFront();return;}
        root=new VBox(12);root.getStyleClass().addAll("scoreboard","dark");root.setPadding(new Insets(20));
        root.setMinSize(0,0);
        sparringContent=sparring();
        Scene scene=new Scene(root,1100,720);
        for(String css:new String[]{"theme.css","components.css","referee.css"})scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/styles/"+css)).toExternalForm());
        stage=new Stage();stage.setTitle("Chingu Umpire System — Табло");BrandAssets.installIcon(stage);stage.setScene(scene);stage.setMinWidth(720);stage.setMinHeight(500);
        Screen main=owner==null?Screen.getPrimary():Screen.getScreensForRectangle(owner.getX(),owner.getY(),Math.max(1,owner.getWidth()),Math.max(1,owner.getHeight())).stream().findFirst().orElse(Screen.getPrimary());
        Screen external=Screen.getScreens().stream().filter(screen->!screen.equals(main)).findFirst().orElse(null);
        if(external!=null){Rectangle2D bounds=external.getBounds();stage.setX(bounds.getMinX()+20);stage.setY(bounds.getMinY()+20);stage.setWidth(bounds.getWidth()-40);stage.setHeight(bounds.getHeight()-40);}
        stage.setFullScreenExitHint("");
        scene.setOnKeyPressed(e->{if(e.getCode()==javafx.scene.input.KeyCode.F11){stage.setFullScreen(!stage.isFullScreen());e.consume();}});
        render();if(lastSnapshot!=null)update(lastSnapshot);stage.show();if(external!=null)stage.setFullScreen(true);
        if(external==null&&owner!=null){if(owner instanceof Stage operator)operator.toFront();owner.requestFocus();}
    }

    private VBox sparring(){
        header=headerCaption(title());
        redName=scrolling("",.054,.049,true,"sb-name");
        blueName=scrolling("",.054,.049,true,"sb-name");
        redClub=scrolling("",.032,.029,false,"sb-club");
        blueClub=scrolling("",.032,.029,false,"sb-club");
        redScore=audience("0","sb-total",.29,.19,.34,true,false);
        blueScore=audience("0","sb-total",.29,.19,.34,true,false);
        time=audience("","sb-clock-value",.17,.145,.29,true,false);
        phase=audience("","sb-category",.037,.033,.29,true,false);
        result=audience("","sb-team",.034,.029,.29,true,true);
        VBox clock=new VBox(6,phase,time,result);clock.setAlignment(Pos.CENTER);clock.setMinSize(0,0);
        GridPane hero=columns(35,30,35);hero.setHgap(16);
        hero.addRow(0,scoreCorner(blueName,blueClub,blueScore,false),clock,scoreCorner(redName,redClub,redScore,true));
        // Both totals must remain the same size; long names scroll in one line.
        redScore.fontProperty().unbind();blueScore.fontProperty().unbind();
        var totalsFont=Bindings.createObjectBinding(()->{
            double h=root.getHeight()>50?root.getHeight():720,w=root.getWidth()>50?root.getWidth():1100;
            double size=Math.min(h*.29,w*.19);
            if(redNumber.getHeight()>1&&blueNumber.getHeight()>1)size=Math.min(size,Math.min(redNumber.getHeight(),blueNumber.getHeight())*.78);
            return Font.font("Segoe UI",FontWeight.BOLD,Math.max(18,size));
        },root.widthProperty(),root.heightProperty(),redNumber.heightProperty(),blueNumber.heightProperty());
        redScore.fontProperty().bind(totalsFont);blueScore.fontProperty().bind(totalsFont);
        RowConstraints heroRow=new RowConstraints();heroRow.setVgrow(Priority.ALWAYS);hero.getRowConstraints().add(heroRow);
        GridPane pen=columns(35,30,35);pen.setVgap(0);pen.getStyleClass().add("sb-pen-panel");
        for(int i=0;i<2;i++){
            penalties[i*2]=audience("0","sb-score-red",.046,.039,.34,true,false);
            penalties[i*2+1]=audience("0","sb-score-blue",.046,.039,.34,true,false);
            Label label=audience(i==0?"Замечания":"Предупреждения","sb-team",.032,.029,.30,false,false);
            pen.addRow(i,penalties[i*2+1],label,penalties[i*2]);
        }
        // Audience blue/red sides are opposite the operator's red/blue sides.
        // The near/far rows are also reversed: audience top = operator bottom.
        HBox upper=judgeRow(2,3),lower=judgeRow(1,0);
        VBox content=new VBox(10,headerRow(header),upper,hero,pen,lower);content.setMinSize(0,0);content.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);
        VBox.setVgrow(hero,Priority.ALWAYS);return content;
    }
    private VBox scoreCorner(MarqueeText name,MarqueeText club,Label score,boolean red){
        StackPane number=new StackPane(score);number.setMinSize(0,0);VBox.setVgrow(number,Priority.ALWAYS);if(red)redNumber=number;else blueNumber=number;
        VBox box=new VBox(3,name,club,number);box.getStyleClass().addAll("sb-restored-corner",red?"sb-red-card":"sb-blue-card");
        box.setAlignment(Pos.TOP_CENTER);box.setMinSize(0,0);box.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);
        box.paddingProperty().bind(Bindings.createObjectBinding(()->new Insets(
            clamp(root.getHeight()*.015,10,20),clamp(root.getWidth()*.018,16,36),6,clamp(root.getWidth()*.018,16,36)),root.widthProperty(),root.heightProperty()));
        return box;
    }
    private HBox judgeRow(int a,int b){
        HBox row=new HBox(judgeCard(a),judgeCard(b));row.setAlignment(Pos.CENTER);
        row.spacingProperty().bind(root.widthProperty().multiply(.115));return row;
    }
    private VBox judgeCard(int i){
        Label title=audience("Судья "+(i+1),"sb-judge-number",.025,.022,.30,false,false);
        judge[i][1]=audience("0","sb-score-blue",.043,.038,.15,true,false);
        judge[i][0]=audience("0","sb-score-red",.043,.038,.15,true,false);
        Label separator=audience(":","sb-team",.030,.027,.05,false,false);
        HBox values=new HBox(14,judge[i][1],separator,judge[i][0]);values.setAlignment(Pos.CENTER);
        VBox card=new VBox(0,title,values);card.setAlignment(Pos.CENTER);card.getStyleClass().add("sb-judge");
        card.setMinWidth(0);card.prefWidthProperty().bind(root.widthProperty().multiply(.245));card.setMaxWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(card,Priority.ALWAYS);judgeCards[i]=card;return card;
    }
    private static GridPane columns(double... sizes){
        GridPane grid=new GridPane();grid.setMinSize(0,0);grid.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);
        for(double w:sizes){ColumnConstraints c=new ColumnConstraints();c.setPercentWidth(w);c.setMinWidth(0);c.setHgrow(Priority.ALWAYS);grid.getColumnConstraints().add(c);}
        return grid;
    }
    public void update(Snapshot s){
        if(s==null)return;lastSnapshot=s;
        if(mode!=Mode.SPARRING){mode=Mode.SPARRING;if(root!=null)render();}
        if(root==null)return;
        redName.setText(s.red().name());blueName.setText(s.blue().name());redClub.setText(clubOnly(s.red().club()));blueClub.setText(clubOnly(s.blue().club()));
        redScore.setText(""+s.redVotes());blueScore.setText(""+s.blueVotes());time.setText(RefereeView.format(s.remaining()));phase.setText(RefereeView.phase(s));
        result.setText(s.finished()?RefereeView.resultText(s):(!s.running()&&s.started()&&s.remaining()>0?"Пауза":""));
        penalties[0].setText(""+s.redRemarks());penalties[1].setText(""+s.blueRemarks());penalties[2].setText(""+s.redWarnings());penalties[3].setText(""+s.blueWarnings());
        for(int i=0;i<4;i++){var j=s.judges().get(i);judge[i][0].setText(""+j.red());judge[i][1].setText(""+j.blue());lead(judgeCards[i],"sb-lead-red",j.red()>j.blue());lead(judgeCards[i],"sb-lead-blue",j.blue()>j.red());}
    }
    private static String clubOnly(String s){if(s==null)return "";int delimiter=s.indexOf(" · ");return delimiter<0?s:s.substring(0,delimiter);}
    private static void lead(VBox card,String css,boolean active){if(active&&!card.getStyleClass().contains(css))card.getStyleClass().add(css);else if(!active)card.getStyleClass().remove(css);}
    public void close(){if(stage!=null)stage.close();}

    private void render(){
        if(root==null)return;
        header.setText(title());Node main;
        if(mode==Mode.SPARRING)main=sparringContent;
        else if(mode==Mode.TUL&&tul!=null)main=tulDisplay();
        else if(!preparing.isEmpty())main=preparationDisplay();
        else{
            var logo=BrandAssets.wordmark(true);logo.fitWidthProperty().bind(Bindings.min(root.widthProperty().multiply(.62),1050));logo.fitHeightProperty().bind(root.heightProperty().multiply(.46));
            StackPane brand=new StackPane(logo);brand.setAlignment(Pos.CENTER);main=brand;
        }
        if(main instanceof Region region){region.setMinSize(0,0);region.setMaxSize(Double.MAX_VALUE,Double.MAX_VALUE);}
        VBox.setVgrow(main,Priority.ALWAYS);root.getChildren().setAll(main);
    }
    /** Quiet, left-aligned category header in the original scoreboard style. */
    private Label headerCaption(String text){
        Label label=audience(text,"sb-display-header",.031,.028,.76,true,false);
        label.setAlignment(Pos.CENTER_LEFT);label.setTextAlignment(javafx.scene.text.TextAlignment.LEFT);
        HBox.setHgrow(label,Priority.ALWAYS);return label;
    }
    private HBox headerRow(Label category){
        Label location=audience("","sb-display-location",.025,.024,.22,false,false);
        location.textProperty().bind(matName);location.setAlignment(Pos.CENTER_RIGHT);
        location.visibleProperty().bind(matName.isNotEmpty());location.managedProperty().bind(location.visibleProperty());
        location.setMaxWidth(Region.USE_PREF_SIZE);
        HBox row=new HBox(16,category,location);row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("sb-display-header-row");return row;
    }
    private VBox tulDisplay(){
        boolean next=!preparing.isEmpty();
        VBox block=new VBox();block.setMinSize(0,0);block.setAlignment(Pos.CENTER);
        block.spacingProperty().bind(Bindings.createDoubleBinding(()->clamp(root.getHeight()*.042,18,44),root.heightProperty()));
        block.getChildren().add(pair(tul,next?.071:.080,next?.035:.040,false));
        if(next){
            Prepared p=preparing.getFirst();
            Label heading=audience("Готовятся","sb-ready-heading",.036,.032,.32,true,false);
            heading.setAlignment(Pos.CENTER_LEFT);heading.setMaxWidth(Region.USE_PREF_SIZE);
            Label category=audience(p.caption(),"sb-display-location",.027,.024,.64,false,false);
            category.setAlignment(Pos.CENTER_RIGHT);HBox.setHgrow(category,Priority.ALWAYS);
            HBox line=new HBox(22,heading,category);line.setAlignment(Pos.CENTER_LEFT);
            VBox nextBlock=new VBox(10,line,pair(p,.048,.027,true));
            nextBlock.getStyleClass().add("sb-next-section");nextBlock.setMinSize(0,0);
            block.getChildren().add(nextBlock);
        }
        return centeredScreen(tul.caption(),block);
    }
    private VBox preparationDisplay(){
        Prepared p=preparing.getFirst();
        Label title=audience("Готовятся","sb-ready-heading",.048,.043,.95,true,false);
        VBox block=new VBox(20,title,pair(p,.075,.038,false));block.setAlignment(Pos.CENTER);block.setMinSize(0,0);
        return centeredScreen(p.caption(),block);
    }
    private VBox centeredScreen(String category,VBox block){
        // Keep equal breathing room above and below the composition rather than
        // stretching a single card across an entire mostly empty screen.
        block.setMaxWidth(Double.MAX_VALUE);block.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane body=new StackPane(block);body.setAlignment(Pos.CENTER);body.setMinSize(0,0);
        VBox content=new VBox(12,headerRow(headerCaption(category)),body);content.setMinSize(0,0);
        VBox.setVgrow(body,Priority.ALWAYS);return content;
    }
    private GridPane pair(Prepared p,double nameSize,double teamSize,boolean compact){
        GridPane corners=columns(50,50);
        corners.hgapProperty().bind(Bindings.createDoubleBinding(()->clamp(root.getWidth()*.015,12,30),root.widthProperty()));
        corners.addRow(0,pairCorner(p.blue(),p.blueClub(),nameSize,teamSize,false,compact),pairCorner(p.red(),p.redClub(),nameSize,teamSize,true,compact));
        return corners;
    }
    private VBox pairCorner(String name,String club,double nameSize,double teamSize,boolean red,boolean compact){
        MarqueeText person=scrolling(name,nameSize,nameSize,true,"sb-name");
        MarqueeText team=scrolling(club,teamSize,teamSize,false,"sb-club");
        VBox box=new VBox(5,person,team);box.setAlignment(Pos.CENTER);box.setMinSize(0,0);box.setMaxWidth(Double.MAX_VALUE);
        box.getStyleClass().addAll("sb-prepared-card",red?"sb-red-card":"sb-blue-card");
        box.paddingProperty().bind(Bindings.createObjectBinding(()->{
            double h=clamp(root.getHeight()*(compact?.018:.032),12,38),w=clamp(root.getWidth()*.025,18,48);
            return new Insets(h,w,h,w);
        },root.widthProperty(),root.heightProperty()));
        return box;
    }
    private static double clamp(double value,double low,double high){return Math.max(low,Math.min(high,value));}
    private MarqueeText scrolling(String value,double heightScale,double widthScale,boolean bold,String css){
        MarqueeText node=new MarqueeText(value,28,bold,css);
        node.fontSizeProperty().bind(Bindings.createDoubleBinding(()->{
            double h=root.getHeight()>50?root.getHeight():720,w=root.getWidth()>50?root.getWidth():1100;
            return Math.max(12,Math.min(h*heightScale,w*widthScale));
        },root.widthProperty(),root.heightProperty()));
        return node;
    }
    /**
     * Fit real glyph bounds, not a fixed px font size. Athlete names use MarqueeText.
     * The design font size is proportional to the screen height but also bounded
     * by available width and row height, including very long category names.
     */
    private Label audience(String value,String css,double heightScale,double widthScale,double column,boolean bold,boolean wrap){
        Label label=new Label(value==null?"":value);label.getStyleClass().add(css);label.setAlignment(Pos.CENTER);label.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);label.setMinWidth(0);label.setMaxWidth(Double.MAX_VALUE);label.setWrapText(wrap);label.setTextOverrun(OverrunStyle.CLIP);
        label.fontProperty().bind(Bindings.createObjectBinding(()->{
            double h=root.getHeight()>50?root.getHeight():720,w=root.getWidth()>50?root.getWidth():1100;
            double cap=Math.max(12,Math.min(h*heightScale,w*widthScale));
            double available=Math.max(25,(w-54)*column-22);
            FontWeight weight=bold?FontWeight.BOLD:FontWeight.NORMAL;
            Text measure=new Text(label.getText()==null?"":label.getText());double low=8,high=cap;
            // Keep at most two lines, with a height budget based on the design size.
            for(int i=0;i<9;i++){
                double mid=(low+high)/2;measure.setFont(Font.font("Segoe UI",weight,mid));measure.setWrappingWidth(0);
                double line=measure.getLayoutBounds().getHeight();
                if(wrap)measure.setWrappingWidth(available);
                boolean fits=measure.getLayoutBounds().getWidth()<=available+1&&(!wrap||measure.getLayoutBounds().getHeight()<=line*2.08);
                if(fits)low=mid;else high=mid;
            }
            return Font.font("Segoe UI",weight,low);
        },root.widthProperty(),root.heightProperty(),label.textProperty()));
        return label;
    }
}
