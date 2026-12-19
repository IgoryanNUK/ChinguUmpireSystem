package ru.cus.client.ui.registry;

import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import ru.cus.client.api.*;
import ru.cus.client.ui.CompactNavigation;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import java.util.function.*;
import static ru.cus.client.ui.registry.RegistryUi.*;

public final class OfficialsWorkspace extends BorderPane {
    private final CategoryClient client;private final AuthClient.Workspace session;private final BooleanSupplier dark;private final Consumer<Boolean> busy;private final Runnable expired;
    private final Map<UUID,LocalFightOrder> fightOrders=new HashMap<>();
    private CategoryPage page;private DistributionPage.ViewState distributionState;private final ru.cus.client.ui.BrandAssets brand;private final CompactNavigation nav=new CompactNavigation();
    public OfficialsWorkspace(AuthClient api,AuthClient.Workspace session,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,Runnable logout){
        this.client=new CategoryClient(api,session.session(),session.identity().tournamentId());this.session=session;this.dark=dark;this.busy=busy;this.expired=expired;
        getStyleClass().addAll("workspace","tournament-workspace");
        brand=new ru.cus.client.ui.BrandAssets(true,dark.getAsBoolean());
        var separator=new Separator();var event=wrap(session.tournamentName(),"work-item-title");var role=wrap(session.identity().role()==AuthClient.Role.ARBITER?"Арбитр · "+session.matName():"Главный судья","muted");
        nav.getChildren().addAll(brand,separator,event,role);nav.expandedOnly(brand,separator,event,role);
        if(session.identity().role()==AuthClient.Role.CHIEF_JUDGE){
            nav.getChildren().addAll(navButton("Положение","Полож.",()->show("rules",null)),navButton("Категории","Кат.",()->show("total",null)),navButton("Пульки","Пульки",()->show("brackets",null)),navButton("Распределение","Расп.",()->show("board",null)));
        }
        Region spacer=new Region();VBox.setVgrow(spacer,Priority.ALWAYS);nav.getChildren().addAll(spacer,navButton("Выйти","Выход",()->{if(page==null||page.canLeave())logout.run();}));
        if(session.identity().role()==AuthClient.Role.ARBITER){page=new MatWorkspace(client,dark,busy,expired,session.identity().matId(),session.matName(),"Выйти",logout,fightOrders.computeIfAbsent(session.identity().matId(),k->new LocalFightOrder()));setCenter(page);page.reload();}
        else {setLeft(nav);show("total",null);}
    }
    private Button navButton(String title,String shortText,Runnable r){Button b=new Button(title);b.getStyleClass().add("nav-button");b.setMaxWidth(Double.MAX_VALUE);b.setAlignment(Pos.CENTER_LEFT);b.setOnAction(e->r.run());nav.register(b,shortText);return b;}
    private void show(String mode,UUID bracket){
        if(page!=null){if(!page.canLeave())return;page.dispose();setLeft(nav);}
        page=switch(mode){
            case "rules"->new CategoryRulesPage(client,dark,busy,expired,true);
            case "total"->new TotalPage(client,dark,busy,expired);
            case "board"->new DistributionPage(client,dark,busy,expired,id->{if(page instanceof DistributionPage board)distributionState=board.viewState();show("brackets",id);});
            default->new BracketsPage(client,dark,busy,expired,false,bracket,session.identity().role()==AuthClient.Role.ARBITER?session.identity().matId():null);
        };
        if(page instanceof DistributionPage board){
            board.onMat(mat->{distributionState=board.viewState();showMat(id(mat),t(mat,"name"));});
            if(distributionState!=null){board.restore(distributionState);distributionState=null;}
        }
        if(page instanceof BracketsPage bp){setLeft(nav);bp.onFight(payload->showMat(uuidFromHeader(payload),payload.path("matName").asText("Доянг"),payload));}
        setCenter(page);page.reload();
    }
    private UUID uuidFromHeader(com.fasterxml.jackson.databind.JsonNode payload){return UUID.fromString(payload.path("detail").path("bracket").path("matId").asText());}
    private void showMat(UUID mat,String name){showMat(mat,name,null);}
    private void showMat(UUID mat,String name,com.fasterxml.jackson.databind.JsonNode fight){
        if(page!=null){if(!page.canLeave())return;page.dispose();}
        page=new MatWorkspace(client,dark,busy,expired,mat,name,"К распределению",()->show("board",null),fightOrders.computeIfAbsent(mat,k->new LocalFightOrder()));if(fight!=null)((MatWorkspace)page).openAfterReload(fight);setLeft(null);setCenter(page);page.reload();
    }
    public boolean canLeave(){return page==null||page.canLeave();}
    public void poll(){if(page!=null)page.poll();}
    public void updateTheme(){brand.setDark(dark.getAsBoolean());}
    public void dispose(){if(page!=null)page.dispose();fightOrders.clear();}
}
