package ru.cus.client.ui.referee;

import javafx.animation.AnimationTimer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.value.ChangeListener;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.stage.Window;

/** One readable line, centered if it fits, smoothly scrolls only when it does not.
 * Animation follows the scene/window lifetime and never scrolls an invisible screen. */
final class MarqueeText extends Region {
    private final Text first=new Text(),second=new Text();
    private final DoubleProperty size=new SimpleDoubleProperty();
    private long origin,lastFrame;
    private Window window;
    private final ChangeListener<Boolean> windowShowing=(o,a,b)->syncAnimation();
    private final ChangeListener<Window> sceneWindow=(o,a,b)->attachWindow(b);
    private final AnimationTimer timer=new AnimationTimer(){@Override public void handle(long now){lastFrame=now;place(now);}};
    MarqueeText(String value,double fontSize,boolean bold,String... style){
        size.set(fontSize);setMinWidth(0);setMaxWidth(Double.MAX_VALUE);setPickOnBounds(false);
        for(Text node:new Text[]{first,second}){
            node.setManaged(false);node.setMouseTransparent(true);node.getStyleClass().addAll(style);
            node.fontProperty().bind(Bindings.createObjectBinding(()->Font.font("Segoe UI",bold?FontWeight.BOLD:FontWeight.NORMAL,size.get()),size));
        }
        minHeightProperty().bind(size.multiply(1.40));prefHeightProperty().bind(minHeightProperty());maxHeightProperty().bind(minHeightProperty());
        Rectangle clip=new Rectangle();clip.widthProperty().bind(widthProperty());clip.heightProperty().bind(heightProperty());setClip(clip);
        getChildren().addAll(first,second);setText(value);
        sceneProperty().addListener((o,old,next)->{
            if(old!=null)old.windowProperty().removeListener(sceneWindow);
            if(next!=null){next.windowProperty().addListener(sceneWindow);attachWindow(next.getWindow());}
            else attachWindow(null);
        });
        size.addListener((o,a,b)->{origin=0;requestLayout();});
    }
    DoubleProperty fontSizeProperty(){return size;}
    void setText(String value){
        String s=value==null?"":value;
        if(!s.equals(first.getText())){first.setText(s);second.setText(s);setAccessibleText(s);origin=0;requestLayout();}
    }
    private void attachWindow(Window next){
        if(window!=null)window.showingProperty().removeListener(windowShowing);
        window=next;if(next!=null)next.showingProperty().addListener(windowShowing);syncAnimation();
    }
    private void syncAnimation(){
        if(window!=null&&window.isShowing()){origin=0;timer.start();}
        else timer.stop();
    }
    @Override protected void layoutChildren(){place(lastFrame);}
    private void place(long now){
        double w=first.getLayoutBounds().getWidth(),h=first.getLayoutBounds().getHeight();
        double viewport=Math.max(0,getWidth()),centerY=(getHeight()-h)/2+first.getBaselineOffset();
        first.setY(centerY);second.setY(centerY);
        if(w<=viewport){first.setX((viewport-w)/2);second.setVisible(false);origin=0;return;}
        if(origin==0)origin=now;
        double gap=Math.max(48,size.get()*2),speed=Math.max(42,Math.min(115,size.get()*1.55));
        double offset=(Math.max(0,(now-origin)/1e9-1.6)*speed)%(w+gap);
        first.setX(-offset);second.setX(w+gap-offset);second.setVisible(true);
    }
}
