package ru.cus.client.ui.registry;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import ru.cus.client.api.AuthClient;
import ru.cus.client.api.CategoryClient;
import ru.cus.client.ui.tournaments.StyledDialogs;
import java.util.concurrent.*;
import java.util.function.*;
import static ru.cus.client.ui.registry.RegistryUi.*;

public abstract class CategoryPage extends VBox {
    protected final CategoryClient api;
    protected final BooleanSupplier dark;
    protected final Consumer<Boolean> busyChanged;
    protected final Runnable expired;
    protected final Label notice=wrap("","tournament-message");
    protected boolean busy, fresh, disposed, mutation, dialogOpen;
    private boolean polling;
    protected CategoryPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busyChanged,Runnable expired){
        super(14);this.api=api;this.dark=dark;this.busyChanged=busyChanged;this.expired=expired;
        getStyleClass().addAll("access-page","registry-page");setPadding(new Insets(24));message("");
    }
    protected void message(String text){notice.setText(text);notice.setVisible(!text.isBlank());notice.setManaged(!text.isBlank());}
    protected boolean ask(String title,String text,String action){
        dialogOpen=true;try{return StyledDialogs.confirm(this,dark.getAsBoolean(),title,text,action);}finally{dialogOpen=false;}
    }
    protected <T> T modal(String title,Form form,Supplier<T> read){
        dialogOpen=true;try{return dialog(this,dark.getAsBoolean(),title,form,read);}finally{dialogOpen=false;}
    }
    public abstract void reload();
    protected abstract void actions();
    public boolean canLeave(){return !busy&&!dialogOpen;}
    public boolean hasPendingMutation(){return mutation;}
    public void dispose(){disposed=true;}
    public void poll(){
        if(busy||dialogOpen||disposed||polling)return;polling=true;
        api.verify().whenComplete((ok,error)->Platform.runLater(()->{
            polling=false;if(disposed||busy)return;
            if(error!=null&&AuthClient.unwrap(error) instanceof AuthClient.Failure f&&f.status()==401){expired.run();return;}
            if(error!=null||!Boolean.TRUE.equals(ok)){fresh=false;message("Связь или текущие соревнования не подтверждены. Обновите данные.");actions();}
        }));
    }
    protected <T> void run(Supplier<CompletableFuture<T>> task,Consumer<T> success,boolean write){
        if(busy||disposed)return;if(write&&!fresh){message("Сначала обновите данные.");return;}busy=true;mutation=write;setDisable(true);busyChanged.accept(true);
        CompletableFuture<T> f;try{f=task.get();}catch(RuntimeException e){f=CompletableFuture.failedFuture(e);}
        f.whenComplete((v,e)->Platform.runLater(()->{
            if(disposed)return;busy=false;mutation=false;setDisable(false);busyChanged.accept(false);
            if(e==null){try{success.accept(v);}catch(RuntimeException ex){fresh=false;message("Ответ сервера не соответствует ожидаемым данным. Обновите список.");}}
            else{
                Throwable cause=AuthClient.unwrap(e);
                if(cause instanceof AuthClient.Failure fail&&fail.status()==401){expired.run();return;}
                if(!(cause instanceof AuthClient.Failure fail&&(fail.status()==400)))fresh=false;
                message((cause instanceof AuthClient.Failure||cause instanceof IllegalArgumentException?cause.getMessage():"Не удалось выполнить операцию.")+(!fresh?" Обновите данные перед повторным действием.":""));
            }
            actions();
        }));
    }
}
