package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.geometry.Insets;
import javafx.scene.input.*;
import ru.cus.client.ui.tournaments.StyledDialogs;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import ru.cus.client.api.CategoryClient;
import ru.cus.client.api.CategoryClient.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.CategoryForms.*;
import static ru.cus.client.ui.registry.WorkflowUi.*;

public final class TotalPage extends CategoryPage {
    private enum Kind {CATEGORY,UNASSIGNED,EXCLUDED}
    private record Person(JsonNode athlete,UUID entry,String reason,String weight,String assignment,boolean warning){}
    private record Group(Kind kind,UUID id,String discipline,Parameters parameters,List<Person> people,boolean approved,String name){}
    private final ListView<Group> groups=list(this::groupItem);
    private final ListView<Person> members=list(this::personItem);
    private final Label memberInfo=wrap("","muted");
    private final VBox suggestions=new VBox(6);
    private boolean selectingMembers;
    private final MenuButton categoryMenu=new MenuButton("Категория ▾");
    private final MenuItem renameItem=new MenuItem("Переименовать…"), editItem=new MenuItem("Границы категории…"), mergeItem=new MenuItem("Объединить с…"), removeItem=new MenuItem("Удалить категорию…");
    private final ComboBox<String> agesFilter=combo(List.of("Все возрасты"),x->x,"Все возрасты"), sexFilter=combo(List.of("","MALE","FEMALE"),x->x.isEmpty()?"Любой пол":sexName(x),"");
    private final CheckBox problems=new CheckBox("Требуют решения");
    private List<JsonNode> brackets=List.of();
    private final ComboBox<String> filter=combo(List.of(""),s->s.isEmpty()?"Все дисциплины":s,"");
    private final TextField search=text("");
    private final CheckBox singles=new CheckBox("Одиночные");
    private final Label memberTitle=label("Участники","section-title"),summary=label("","muted");
    private final Button refresh,create,approve,move,approveReady;
    private Setup setup;
    private List<Group> all=List.of();

    public TotalPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired){
        super(api,dark,busy,expired);
        refresh=button("Обновить",false,this::reload);approveReady=button("Утвердить готовые",true,this::approveVisible);
        create=button("+ Категория",false,this::create);approve=button("Утвердить",true,this::approve);
        move=button("Перенести…",false,()->chooseTarget(selected(),members.getSelectionModel().getSelectedItem(),false));
        categoryMenu.getStyleClass().add("quiet-button");categoryMenu.setText("Категория");
        categoryMenu.getItems().addAll(renameItem,editItem,mergeItem,new SeparatorMenuItem(),removeItem);
        renameItem.setOnAction(e->rename());editItem.setOnAction(e->edit());mergeItem.setOnAction(e->chooseTarget(selected(),null,true));removeItem.setOnAction(e->remove());
        filter.setPrefWidth(172);search.setPromptText("Категория или ФИО");search.setPrefWidth(190);
        groups.getSelectionModel().selectedItemProperty().addListener((o,a1,b1)->renderMembers());
        members.getSelectionModel().selectedItemProperty().addListener((o,a1,b1)->{actions();if(!selectingMembers)showSuggestions();});
        filter.valueProperty().addListener((o,a1,b1)->render());search.textProperty().addListener((o,a1,b1)->render());singles.selectedProperty().addListener((o,a1,b1)->render());problems.selectedProperty().addListener((o,a1,b1)->render());
        agesFilter.valueProperty().addListener((o,a1,b1)->render());sexFilter.valueProperty().addListener((o,a1,b1)->render());
        var filters=new FlowPane(8,7,filter,agesFilter,sexFilter,search,singles,problems);
        VBox left=new VBox(7,new FlowPane(7,5,summary,create),groups);left.setMinWidth(210);left.setPrefWidth(320);left.setPadding(new Insets(0,8,0,0));
        VBox right=new VBox(7,memberTitle,memberInfo,new FlowPane(7,7,move,categoryMenu,approve),members,suggestions);right.setMinWidth(220);right.setPadding(new Insets(0,0,0,8));
        SplitPane split=new SplitPane(left,right);split.getStyleClass().add("workflow-split");split.setDividerPositions(.32);VBox.setVgrow(split,Priority.ALWAYS);
        getChildren().addAll(row(label("Тотальник","section-title"),space(),refresh,approveReady),filters,split,notice);actions();
    }
    private javafx.scene.Node groupItem(Group g){
        String heading=disciplineName(g.discipline())+(g.parameters()==null?"":" · "+ages(g.parameters())+" лет · "+sexShort(g.parameters().sex()));
        String status=g.kind()!=Kind.CATEGORY?"":g.approved()?"Утверждена":g.people().size()==1?"Одиночка":"Не утверждена";
        var br=brackets.stream().filter(b->Objects.equals(uuid(b,"categoryId"),g.id())).findFirst().orElse(null);
        if(br!=null)status+=" · Пулька №"+t(br,"number")+(br.path("currentRevision").asBoolean()?"":" (устарела)");
        Label name=wrap(g.name(),"work-item-title");name.setMinWidth(0);HBox.setHgrow(name,Priority.ALWAYS);
        Label count=label(""+g.people().size(),"work-count");
        VBox b=new VBox(3,wrap(heading,"muted"),row(name,count));
        if(!status.isBlank())b.getChildren().add(wrap(status,g.people().size()==1?"work-warning":"muted"));
        if(g.parameters()!=null)b.getChildren().add(wrap(ranksLabel(g.parameters())+(isSparring(g.discipline())?" · "+weights(g.parameters()):""),"muted"));
        b.setMinWidth(0);
        if(g.kind()==Kind.CATEGORY){
            b.setOnDragDetected(e->{if(!fresh||busy||started(g))return;var db=b.startDragAndDrop(TransferMode.MOVE);var c=new ClipboardContent();c.putString("category:"+g.id());db.setContent(c);e.consume();});
            ContextMenu menu=new ContextMenu();
            MenuItem merge=new MenuItem("Объединить с…"),rename=new MenuItem("Переименовать…"),delete=new MenuItem("Удалить категорию…");
            merge.setOnAction(e->{groups.getSelectionModel().select(g);chooseTarget(g,null,true);});rename.setOnAction(e->{groups.getSelectionModel().select(g);rename();});delete.setOnAction(e->{groups.getSelectionModel().select(g);remove();});
            menu.getItems().addAll(rename,merge,delete);
            b.setOnContextMenuRequested(e->{if(fresh&&!busy&&!started(g)){menu.show(b,e.getScreenX(),e.getScreenY());e.consume();}});
        }
        b.setOnDragOver(e->{if(dragAllowed(g,e.getDragboard().getString())){e.acceptTransferModes(TransferMode.MOVE);b.getStyleClass().add("drop-target");}e.consume();});
        b.setOnDragExited(e->b.getStyleClass().remove("drop-target"));
        b.setOnDragDropped(e->{String payload=e.getDragboard().getString();boolean ok=dragAllowed(g,payload);b.getStyleClass().remove("drop-target");e.setDropCompleted(ok);e.consume();if(ok)javafx.application.Platform.runLater(()->drop(g,payload));});
        return b;
    }
    private Group groupForEntry(UUID entry){return all.stream().filter(g->g.people().stream().anyMatch(p->p.entry().equals(entry))).findFirst().orElse(null);}
    private Group groupForCategory(UUID id){return all.stream().filter(g->id.equals(g.id())).findFirst().orElse(null);}
    private boolean dragAllowed(Group target,String payload){
        if(!fresh||busy||payload==null||target.kind()!=Kind.CATEGORY||started(target))return false;
        try{int i=payload.indexOf(':');if(i<0)return false;UUID id=UUID.fromString(payload.substring(i+1));
            Group source=payload.startsWith("person:")?groupForEntry(id):payload.startsWith("category:")?groupForCategory(id):null;
            return source!=null&&source!=target&&!Objects.equals(source.id(),target.id())&&source.kind()!=Kind.EXCLUDED&&!started(source)&&source.discipline().equals(target.discipline());
        }catch(IllegalArgumentException ex){return false;}
    }
    private void drop(Group target,String payload){
        UUID id=UUID.fromString(payload.substring(payload.indexOf(':')+1));
        if(payload.startsWith("person:")){Group source=groupForEntry(id);if(source!=null)transfer(source,target,source.people().stream().filter(p->id.equals(p.entry())).findFirst().orElseThrow(),false);}
        else {Group source=groupForCategory(id);if(source!=null)transfer(source,target,null,true);}
    }
    private javafx.scene.Node personItem(Person p){
        VBox v=item(fio(p.athlete()),t(p.athlete(),"clubName")+" · "+t(p.athlete(),"coachName"));
        v.getChildren().add(wrap(t(p.athlete(),"age")+" лет · "+ru.cus.client.registry.RegistrationFields.rankLabel(t(p.athlete(),"technicalRank"))+(p.weight().isBlank()?"":" · "+p.weight()+" кг"),"muted"));
        if(!p.reason().isBlank())v.getChildren().add(wrap(p.reason(),"work-warning"));
        v.setOnDragDetected(e->{Group g=groupForEntry(p.entry());if(!fresh||busy||g==null||g.kind()==Kind.EXCLUDED||started(g))return;var db=v.startDragAndDrop(TransferMode.MOVE);var c=new ClipboardContent();c.putString("person:"+p.entry());db.setContent(c);e.consume();});
        MenuItem transfer=new MenuItem("Перенести в категорию…"),unassign=new MenuItem("В нераспределённые");
        transfer.setOnAction(e->chooseTarget(groupForEntry(p.entry()),p,false));unassign.setOnAction(e->unassign(groupForEntry(p.entry()),p));
        v.setOnContextMenuRequested(e->{Group g=groupForEntry(p.entry());if(g!=null&&fresh&&!busy&&!started(g)&&g.kind()!=Kind.EXCLUDED){unassign.setDisable(g.kind()!=Kind.CATEGORY);new ContextMenu(transfer,unassign).show(v,e.getScreenX(),e.getScreenY());e.consume();}});
        v.setOnMouseClicked(e->{if(e.getClickCount()==2&&e.getButton()==MouseButton.PRIMARY)chooseTarget(groupForEntry(p.entry()),p,false);});
        return v;
    }
    private Integer ageBound(int index){String a=agesFilter.getValue();if(a==null||a.equals("Все возрасты"))return null;String[] parts=a.split("–");return Integer.parseInt(parts[Math.min(index,parts.length-1)]);}
    private boolean ageMatches(Group g){Integer a=ageBound(0),b=ageBound(1);return a==null||g.parameters()!=null&&g.parameters().ageMin()<=b&&g.parameters().ageMax()>=a||g.parameters()==null&&g.people().stream().anyMatch(p->p.athlete().path("age").asInt()>=a&&p.athlete().path("age").asInt()<=b);}
    private boolean personInScope(Person p){return (ageBound(0)==null||p.athlete().path("age").asInt()>=ageBound(0)&&p.athlete().path("age").asInt()<=ageBound(1))&&(sexFilter.getValue()==null||sexFilter.getValue().isBlank()||t(p.athlete(),"sex").equals(sexFilter.getValue()));}
    private JsonNode bracketFor(Group g){return g==null||g.id()==null?null:brackets.stream().filter(b->Objects.equals(uuid(b,"categoryId"),g.id())).findFirst().orElse(null);}
    private boolean started(Group g){var b=bracketFor(g);return b!=null&&!t(b,"status").equals("READY");}
    private boolean confirmChange(Group a,Group b){if((a!=null&&(a.approved()||bracketFor(a)!=null))||(b!=null&&(b.approved()||bracketFor(b)!=null)))return ask("Изменить утверждённые составы?","Текущее утверждение затронутых категорий будет сброшено. Готовые пульки станут устаревшими; их нужно отменить явно перед новой жеребьёвкой. История сохранится.","Продолжить");return true;}
    private boolean problem(Group g){return g.kind()!=Kind.CATEGORY||g.people().size()<2||g.people().stream().anyMatch(Person::warning)||brackets.stream().anyMatch(b->Objects.equals(uuid(b,"categoryId"),g.id())&&!b.path("currentRevision").asBoolean());}
    private boolean isSparring(String d){return setup!=null&&setup.disciplines().stream().anyMatch(n->t(n,"id").equals(d)&&t(n,"code").equals("SPARRING"));}
    private String disciplineName(String id){return setup==null?id:setup.disciplines().stream().filter(n->t(n,"id").equals(id)).map(n->t(n,"name")).findFirst().orElse(id);}
    private JsonNode discipline(String id){return setup.disciplines().stream().filter(n->t(n,"id").equals(id)).findFirst().orElseThrow();}
    @Override public void reload(){
        // Synchronization is explicit on entry/refresh, not a destructive background polling action.
        run(()->api.setup().thenCompose(s->api.generate().thenCombine(api.brackets(false),(n,b)->new Object[]{s,n.path("total"),b})),v->{setup=(Setup)v[0];brackets=(List<JsonNode>)v[2];apply((JsonNode)v[1],false);},false);
    }
    private static String reason(String s){return switch(s){
        case "NO_RULES"->"Нет правил";case "NO_MATCH"->"Нет подходящего правила";case "AMBIGUOUS_RULES"->"Несколько правил";
        case "MISSING_WEIGHT"->"Нет веса";case "NOT_GENERATED"->"Подходящая категория требует ручного решения";case "MANUALLY_UNASSIGNED"->"Назначение снято вручную";
        case "SEX_MISMATCH"->"Пол не совпадает";case "AGE_MISMATCH"->"Возраст вне границ";case "RANK_MISMATCH"->"Квалификация вне границ";case "WEIGHT_MISMATCH"->"Вес вне границ";
        case "DISCIPLINE_DISABLED"->"Дисциплина отключена";case "MEDICAL_NOT_ADMITTED"->"Нет мед. допуска";case "ATHLETE_NO_SHOW","ENTRY_NO_SHOW"->"Неявка";
        case "ATHLETE_WITHDRAWN","ENTRY_WITHDRAWN"->"Снят";case "ATHLETE_DISQUALIFIED","ENTRY_DISQUALIFIED"->"Дисквалифицирован";default->s;};}
    private Person person(JsonNode n,String fallback){
        JsonNode a=n.path("athlete");
        if(!a.isObject())throw new IllegalArgumentException("Invalid athlete");
        List<String> info=new ArrayList<>();if(!fallback.isBlank())info.add(reason(fallback));
        n.path("warnings").forEach(w->info.add(reason(w.asText())));
        if(!t(n,"exclusion").isBlank())info.add(reason(t(n,"exclusion")));if(!t(n,"overrideReason").isBlank())info.add(t(n,"overrideReason"));
        String assignment=switch(t(n,"assignmentType")){case "AUTOMATIC"->"Автоматически";case "MANUAL"->"Вручную";default->"—";};
        String weight=t(n,"effectiveWeight");if(weight.isBlank()){weight=t(a,"measuredWeight");if(weight.isBlank())weight=t(a,"declaredWeight");}
        return new Person(a,uuid(n,"entryId"),String.join("; ",info),weight,assignment,!fallback.isBlank()||n.path("warnings").size()>0||!t(n,"exclusion").isBlank());
    }
    private void apply(JsonNode n,boolean mode){
        UUID selected=groups.getSelectionModel().getSelectedItem()==null?null:groups.getSelectionModel().getSelectedItem().id();List<Group> next=new ArrayList<>();
        for(JsonNode g:CategoryClient.nodes(n.path("categories"))){
            JsonNode cat=g.path(mode?"rule":"category"),p=mode?cat:cat.path("parameters");
            List<Person> people=CategoryClient.nodes(g.path("members")).stream().map(m->person(m,"")).toList();
            next.add(new Group(Kind.CATEGORY,id(cat),t(cat,"disciplineId"),parse(p),people,g.path("approved").asBoolean(),t(p,"name")));
        }
        for(Kind kind:List.of(Kind.UNASSIGNED,Kind.EXCLUDED)){
            Map<String,List<Person>> map=new LinkedHashMap<>();
            for(JsonNode u:CategoryClient.nodes(n.path(kind==Kind.UNASSIGNED?"unassigned":"excluded"))){
                JsonNode member=u.has("member")?u.path("member"):u;map.computeIfAbsent(t(u,"disciplineId"),x->new ArrayList<>()).add(person(member,t(u,"reason")));
            }
            map.forEach((d,ps)->next.add(new Group(kind,null,d,null,List.copyOf(ps),false,kind==Kind.UNASSIGNED?"Не распределены":"Исключены")));
        }
        all=next.stream().sorted(Comparator.comparing((Group g)->disciplineName(g.discipline())).thenComparingInt(g->g.parameters()==null?999:g.parameters().ageMin()).thenComparing(g->g.parameters()==null?"":g.parameters().sex()).thenComparingInt(g->g.parameters()==null?0:rankLevel(g.parameters().rankMin())).thenComparing(g->g.parameters()==null?null:g.parameters().weightMin(),Comparator.nullsFirst(Comparator.naturalOrder()))).toList();fresh=true;
        var ages=new ArrayList<String>();ages.add("Все возрасты");java.util.stream.Stream.concat(setup.rules().stream().map(CategoryForms::parse),all.stream().map(Group::parameters).filter(Objects::nonNull)).sorted(Comparator.comparingInt(Parameters::ageMin)).map(CategoryForms::ages).distinct().forEach(ages::add);
        String oldAge=agesFilter.getValue();agesFilter.getItems().setAll(ages);agesFilter.setValue(ages.contains(oldAge)?oldAge:ages.getFirst());
        var current=filter.getValue();List<String> names=new ArrayList<>();names.add("");setup.disciplines().stream().map(d->t(d,"name")).distinct().forEach(names::add);
        filter.getItems().setAll(names);filter.setValue(names.contains(current)?current:"");render();
        if(selected!=null)groups.getItems().stream().filter(g->selected.equals(g.id())).findFirst().ifPresent(g->groups.getSelectionModel().select(g));
        message("");actions();
    }
    private void render(){
        String d=filter.getValue(),q=ru.cus.client.registry.RegistrationFields.norm(search.getText());
        var visible=all.stream().filter(g->d==null||d.isBlank()||d.equals(disciplineName(g.discipline())))
                .filter(this::ageMatches).filter(g->sexFilter.getValue()==null||sexFilter.getValue().isBlank()||g.parameters()!=null&&g.parameters().sex().equals(sexFilter.getValue())||g.parameters()==null&&g.people().stream().anyMatch(p->t(p.athlete(),"sex").equals(sexFilter.getValue())))
                .filter(g->!problems.isSelected()||problem(g))
                .map(g->g.kind()==Kind.CATEGORY?g:new Group(g.kind(),g.id(),g.discipline(),g.parameters(),g.people().stream().filter(this::personInScope).toList(),g.approved(),g.name())).filter(g->g.kind()==Kind.CATEGORY||!g.people().isEmpty())
                .filter(g->!singles.isSelected()||g.kind()==Kind.CATEGORY&&g.people().size()==1)
                .filter(g->ru.cus.client.registry.RegistrationFields.norm(g.name()).contains(q)||g.people().stream().anyMatch(p->ru.cus.client.registry.RegistrationFields.norm(fio(p.athlete())).contains(q))).toList();
        Group before=groups.getSelectionModel().getSelectedItem();groups.getItems().setAll(visible);
        if(visible.contains(before))groups.getSelectionModel().select(before);else if(!visible.isEmpty())groups.getSelectionModel().selectFirst();
        long cats=visible.stream().filter(g->g.kind()==Kind.CATEGORY).count(),one=visible.stream().filter(g->g.kind()==Kind.CATEGORY&&g.people().size()==1).count();
        long unassigned=visible.stream().filter(g->g.kind()==Kind.UNASSIGNED).mapToInt(g->g.people().size()).sum();
        summary.setText("Категории "+cats+" · Одиночки "+one+(unassigned>0?" · Без категории "+unassigned:""));
        renderMembers();
    }
    private void renderMembers(){
        Group g=selected();
        selectingMembers=true;members.getItems().setAll(g==null?List.of():g.people());if(g!=null&&!g.people().isEmpty())members.getSelectionModel().selectFirst();selectingMembers=false;
        memberTitle.setText(g==null?"Участники":g.name()+" · "+g.people().size());
        memberTitle.setMinWidth(0);memberTitle.setWrapText(true);
        memberInfo.setText(g==null?"":g.parameters()==null?disciplineName(g.discipline()):disciplineName(g.discipline())+" · "+ages(g.parameters())+" лет · "+sexName(g.parameters().sex())+" · "+ranksLabel(g.parameters())+(isSparring(g.discipline())?" · "+weights(g.parameters()):"")+(g.approved()?" · Утверждена":""));
        actions();showSuggestions();
    }
    /** Contextual comparison for the most common problem: a lone athlete without an opponent. */
    private void showSuggestions(){
        Group source=selected();Person person=members.getSelectionModel().getSelectedItem();
        suggestions.getChildren().clear();
        boolean show=source!=null&&person!=null&&!started(source)&&(source.kind()==Kind.UNASSIGNED||source.kind()==Kind.CATEGORY&&source.people().size()==1);
        suggestions.setVisible(show);suggestions.setManaged(show);
        members.setPrefHeight(show?Math.min(230,85*Math.max(1,source.people().size())+12):Region.USE_COMPUTED_SIZE);
        members.setMaxHeight(show?230:Double.MAX_VALUE);VBox.setVgrow(members,show?Priority.NEVER:Priority.ALWAYS);
        if(!show)return;
        var choices=all.stream().filter(g->g.kind()==Kind.CATEGORY&&!Objects.equals(source.id(),g.id())&&source.discipline().equals(g.discipline())&&!started(g)&&!g.people().isEmpty())
            .sorted(Comparator.comparingDouble(g->distance(person,g))).limit(2).toList();
        if(choices.isEmpty()){suggestions.getChildren().add(wrap("Нет других категорий этой дисциплины с участниками.","muted"));return;}
        suggestions.getChildren().add(label("Соседние категории","section-title"));
        VBox cards=new VBox(7);
        for(Group target:choices){
            Label name=wrap(target.name()+" · "+target.people().size(),"work-item-title");name.setMinWidth(0);HBox.setHgrow(name,Priority.ALWAYS);
            Button transfer=button("Перенести сюда",false,()->transfer(source,target,person,false));transfer.setDisable(!fresh||busy);
            var heading=new FlowPane(7,4,name,transfer);
            if(source.kind()==Kind.CATEGORY){Button merge=button("Объединить",false,()->transfer(source,target,null,true));merge.setDisable(!fresh||busy);heading.getChildren().add(merge);}
            String diff=mismatch(person,target);
            VBox card=surface(heading,wrap(ages(target.parameters())+" лет · "+sexName(target.parameters().sex())+" · "+ranksLabel(target.parameters())+(isSparring(target.discipline())?" · "+weights(target.parameters()):""),"muted"));
            if(!diff.isBlank())card.getChildren().add(wrap("Отклонение: "+diff.substring(diff.indexOf(": ")+2),"work-warning"));
            else card.getChildren().add(label("Соответствует границам","muted"));
            for(Person p:target.people().stream().limit(3).toList())card.getChildren().add(wrap(fio(p.athlete())+" · "+t(p.athlete(),"clubName")+(p.weight().isBlank()?"":" · "+p.weight()+" кг"),"work-item-title"));
            if(target.people().size()>3)card.getChildren().add(label("Ещё "+(target.people().size()-3),"muted"));
            cards.getChildren().add(card);
        }
        ScrollPane scroll=scroll(cards);scroll.setPrefViewportHeight(230);scroll.setMinHeight(70);VBox.setVgrow(suggestions,Priority.ALWAYS);suggestions.getChildren().add(scroll);
    }
    private double distance(Person p,Group g){
        Parameters a=g.parameters();int age=p.athlete().path("age").asInt();
        double rank=0,weight=0;try{int r=rankLevel(t(p.athlete(),"technicalRank"));rank=Math.max(0,Math.max(rankLevel(a.rankMin())-r,r-rankLevel(a.rankMax())));}catch(Exception e){rank=20;}
        if(isSparring(g.discipline()))try{double w=Double.parseDouble(p.weight());weight=Math.max(0,Math.max(a.weightMin()==null?0:a.weightMin().doubleValue()-w,a.weightMax()==null?0:w-a.weightMax().doubleValue()));}catch(Exception e){weight=100;}
        return (a.sex().equals(t(p.athlete(),"sex"))?0:10000)+100*Math.max(0,Math.max(a.ageMin()-age,age-a.ageMax()))+10*rank+weight;
    }
    private Group selected(){return groups.getSelectionModel().getSelectedItem();}
    private List<JsonNode> enabled(){return setup.disciplines().stream().filter(d->d.path("enabled").asBoolean()&&List.of("TUL","SPARRING").contains(t(d,"code"))).toList();}
    private void create(){
        List<JsonNode> options=enabled();if(options.isEmpty()){message("Нет включённых дисциплин.");return;}
        Form form=new Form();var choice=combo(options,d->t(d,"name"),options.stream().filter(d->t(d,"name").equals(filter.getValue())).findFirst().orElse(options.getFirst()));form.add("Дисциплина",choice);
        JsonNode discipline=modal("Новая категория",form,choice::getValue);if(discipline==null)return;
        var data=CategoryForms.edit(this,"Новая категория",discipline,null,setup.bouts(),false);
        if(data!=null)mutate(()->api.create(new CategoryInput(id(discipline),data.parameters(),null)),"Категория создана.");
    }
    private void edit(){
        Group g=selected();if(g==null)return;
        if(!confirmChange(g,null))return;
        var data=CategoryForms.edit(this,"Изменить категорию",discipline(g.discipline()),g.parameters(),setup.bouts(),true);
        if(data!=null)mutate(()->api.edit(g.id(),new CategoryInput(UUID.fromString(g.discipline()),data.parameters(),data.reason())),"Категория изменена.");
    }
    private void rename(){
        Group g=selected();if(g==null||g.id()==null||started(g)||!confirmChange(g,null))return;
        TextField name=text(g.name());Form form=new Form();form.add("Название",name);
        String result=modal("Переименовать категорию",form,()->{String n=name.getText().strip();if(n.isBlank()||n.length()>300)throw new IllegalArgumentException("Введите название (до 300 символов).");return n;});
        if(result!=null&&!result.equals(g.name()))mutate(()->api.rename(g.id(),result),"Название изменено.");
    }
    private void chooseTarget(Group source,Person person,boolean merging){
        if(!fresh||busy||source==null||started(source)||source.kind()==Kind.EXCLUDED||(!merging&&person==null)||merging&&source.id()==null)return;
        var targets=all.stream().filter(g->g.kind()==Kind.CATEGORY&&g.discipline().equals(source.discipline())&&!Objects.equals(g.id(),source.id())&&!started(g)).toList();
        if(targets.isEmpty()){message("Нет другой доступной категории этой дисциплины.");return;}
        targetDialog(source,person,merging,targets,null);
    }
    private void transfer(Group source,Group target,Person person,boolean merging){
        if(!fresh||busy||started(source)||started(target))return;
        // A straightforward move within the rules needs no modal confirmation.
        if(!merging&&mismatch(person,target).isBlank()&&!source.approved()&&!target.approved()&&bracketFor(source)==null&&bracketFor(target)==null){mutate(()->api.assign(person.entry(),new AssignmentInput(target.id(),null)),"Спортсмен перенесён.");return;}
        targetDialog(source,person,merging,List.of(target),target);
    }
    private void targetDialog(Group source,Person person,boolean merging,List<Group> targets,Group fixed){
        Dialog<ButtonType> d=new Dialog<>();StyledDialogs.style(d,this,dark.getAsBoolean());d.setTitle(merging?"Объединить категории":"Перенести спортсмена");d.setResizable(true);
        var choice=combo(targets,g->g.name()+" · "+g.people().size(),fixed==null?targets.getFirst():fixed);choice.setMaxWidth(Double.MAX_VALUE);choice.setDisable(fixed!=null);
        TextField combinedName=text("");combinedName.setPromptText("Название объединённой категории");combinedName.setManaged(merging);combinedName.setVisible(merging);
        TextArea why=new TextArea();why.setPromptText("Причина отклонения от положения");why.setPrefRowCount(2);why.setWrapText(true);
        Label differences=wrap("","work-warning"),details=wrap("","muted"),error=wrap("","work-warning");
        VBox targetRoster=new VBox(5);ScrollPane roster=scroll(targetRoster);roster.setPrefViewportHeight(190);roster.setMinHeight(100);
        Label from=wrap(source.name()+(merging?" · "+source.people().size():" · "+fio(person.athlete())),"work-item-title");
        Runnable update=()->{Group target=choice.getValue();if(target==null)return;combinedName.setText(target.name());targetRoster.getChildren().setAll(target.people().stream().map(p->item(fio(p.athlete()),t(p.athlete(),"clubName")+" · "+p.weight())).toList());
            if(target.people().isEmpty())targetRoster.getChildren().add(label("Нет участников","muted"));
            var moving=merging?source.people():List.of(person);var stream=java.util.stream.Stream.concat(moving.stream(),merging?target.people().stream():java.util.stream.Stream.empty());
            var diffs=stream.map(p->mismatch(p,target)).filter(x->!x.isBlank()).toList();differences.setText(String.join("\n",diffs));differences.setVisible(!diffs.isEmpty());differences.setManaged(!diffs.isEmpty());
            why.setVisible(!diffs.isEmpty());why.setManaged(!diffs.isEmpty());
            details.setText(ages(target.parameters())+" лет · "+sexName(target.parameters().sex())+" · "+ranksLabel(target.parameters())+(isSparring(target.discipline())?" · "+weights(target.parameters()):"")+"\nПосле переноса: "+(moving.size()+target.people().size())+" спортсменов"+(merging?". Исходная категория будет удалена из тотальника.": ""));
        };
        choice.valueProperty().addListener((o,a,b)->update.run());update.run();
        VBox body=new VBox(8,from,label("В категорию","muted"),choice,combinedName,details,roster,differences,why,error);body.setPrefWidth(530);
        ScrollPane content=scroll(body);content.setPrefViewportHeight(405);d.getDialogPane().setContent(content);d.getDialogPane().setPrefWidth(570);
        ButtonType ok=new ButtonType(merging?"Объединить":"Перенести",ButtonBar.ButtonData.OK_DONE);d.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL,ok);((Button)d.getDialogPane().lookupButton(ok)).getStyleClass().add("primary-button");
        d.getDialogPane().lookupButton(ok).addEventFilter(javafx.event.ActionEvent.ACTION,e->{if(merging&&(combinedName.getText().isBlank()||combinedName.getText().length()>300)){error.setText("Введите название объединённой категории.");e.consume();}else if(why.isManaged()&&why.getText().isBlank()){error.setText("Укажите причину отклонения.");e.consume();}});
        dialogOpen=true;boolean accepted;try{accepted=d.showAndWait().filter(ok::equals).isPresent();}finally{dialogOpen=false;}
        if(!accepted)return;Group target=choice.getValue();if(!confirmChange(source,target))return;
        String reason=why.isManaged()?ru.cus.client.registry.RegistrationFields.nullable(why.getText()):null;
        if(merging){Parameters p=target.parameters();Parameters merged=new Parameters(combinedName.getText().strip(),p.sex(),p.ageMin(),p.ageMax(),p.rankMin(),p.rankMax(),p.weightMin(),p.weightMax(),p.boutRulesId());mutate(()->api.merge(target.id(),new MergeInput(List.of(source.id()),merged,reason)),"Категории объединены.");}
        else mutate(()->api.assign(person.entry(),new AssignmentInput(target.id(),reason)),"Спортсмен перенесён.");
    }
    private String mismatch(Person p,Group c){
        Parameters a=c.parameters();List<String> diffs=new ArrayList<>();int age=p.athlete().path("age").asInt();
        if(!a.sex().equals(t(p.athlete(),"sex")))diffs.add("пол");if(age<a.ageMin()||age>a.ageMax())diffs.add("возраст");
        try{int rank=rankLevel(t(p.athlete(),"technicalRank"));if(rank<rankLevel(a.rankMin())||rank>rankLevel(a.rankMax()))diffs.add("квалификация");}catch(Exception e){diffs.add("квалификация не указана");}
        if(isSparring(c.discipline()))try{var w=new java.math.BigDecimal(p.weight());if(a.weightMin()!=null&&w.compareTo(a.weightMin())<=0||a.weightMax()!=null&&w.compareTo(a.weightMax())>0)diffs.add("вес");}catch(Exception e){diffs.add("нет веса");}
        return diffs.isEmpty()?"":fio(p.athlete())+": "+String.join(", ",diffs);
    }
    private void unassign(Group g,Person p){
        if(g==null||g.id()==null||p==null||started(g)||!confirmChange(g,null))return;
        mutate(()->api.assign(p.entry(),new AssignmentInput(null,null)),"Спортсмен возвращён в нераспределённые.");
    }
    private void remove(){
        Group g=selected();if(g==null||g.id()==null||started(g)||!confirmChange(g,null))return;
        if(ask("Удалить категорию?","«"+g.name()+"» исчезнет из тотальника. "+(g.people().isEmpty()?"":"Участники ("+g.people().size()+") останутся в реестре и перейдут в нераспределённые."),"Удалить"))mutate(()->api.remove(g.id()),"Категория удалена.");
    }
    private List<Group> readyVisible(){return groups.getItems().stream().filter(g->g.kind()==Kind.CATEGORY&&!g.approved()&&!started(g)&&g.people().size()>=2&&g.people().stream().noneMatch(Person::warning)).toList();}
    private void approveVisible(){
        List<Group> ready=readyVisible();if(!fresh||busy||ready.isEmpty())return;
        if(!ask("Утвердить "+ready.size()+" категорий?","Только видимые категории с двумя и более допущенными участниками без отклонений. Остальные останутся для ручной проверки.","Утвердить"))return;
        mutate(()->api.approveBatch(ready.stream().map(Group::id).toList()),"Утверждено категорий: "+ready.size()+".");
    }
    private void approve(){
        Group g=selected();if(g==null||g.id()==null||g.approved()||g.people().size()<2||started(g))return;
        String why=null;
        if(g.people().stream().anyMatch(Person::warning)){
            Form f=new Form();TextArea field=new TextArea();field.setPrefRowCount(2);field.setPromptText("Причина отклонения от положения");f.add("Причина",field);
            why=modal("Утвердить: "+g.name(),f,()->{if(field.getText().isBlank())throw new IllegalArgumentException("Укажите причину.");return field.getText().strip();});if(why==null)return;
        }
        String reason=why;mutate(()->api.approve(g.id(),new ApprovalInput(reason)),"Категория утверждена.");
    }
    private void mutate(Supplier<CompletableFuture<JsonNode>> operation,String info){run(()->operation.get().thenCompose(v->api.total().thenCombine(api.brackets(false),(n,b)->new Object[]{n,b})),v->{brackets=(List<JsonNode>)v[1];apply((JsonNode)v[0],false);message(info);},true);}
    @Override protected void actions(){
        if(refresh==null)return;boolean ok=fresh&&!busy;Group g=selected();boolean cat=g!=null&&g.kind()==Kind.CATEGORY;
        boolean mutable=ok&&cat&&!started(g);
        refresh.setDisable(busy);create.setDisable(!ok);int ready=readyVisible().size();approveReady.setText("Утвердить готовые"+(ready>0?" ("+ready+")":""));approveReady.setDisable(!ok||ready==0);categoryMenu.setDisable(!mutable);
        renameItem.setDisable(!mutable);editItem.setDisable(!mutable);removeItem.setDisable(!mutable);mergeItem.setDisable(!mutable);
        approve.setDisable(!mutable||g.approved()||g.people().size()<2);
        approve.setVisible(cat&&!g.approved());approve.setManaged(approve.isVisible());
        categoryMenu.setVisible(cat);categoryMenu.setManaged(cat);
        move.setDisable(!ok||g==null||g.kind()==Kind.EXCLUDED||started(g)||members.getSelectionModel().getSelectedItem()==null);
    }
}
