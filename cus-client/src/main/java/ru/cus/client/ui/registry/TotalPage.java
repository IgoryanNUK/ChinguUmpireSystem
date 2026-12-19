package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.geometry.Pos;
import javafx.scene.Node;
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
    private final GridPane cards=new GridPane();
    private final ScrollPane cardsScroll=scroll(cards);
    private final Map<Group,VBox> cardNodes=new LinkedHashMap<>();
    private final Map<UUID,VBox> personNodes=new HashMap<>();
    private int cardColumns=1;
    private boolean selectingMembers;
    private final Set<UUID> selectedEntries=new LinkedHashSet<>();
    private final ComboBox<String> agesFilter=combo(List.of("Все возрасты"),x->x,"Все возрасты"), sexFilter=combo(List.of("","MALE","FEMALE"),x->x.isEmpty()?"Любой пол":sexName(x),"");
    private final CheckBox problems=new CheckBox("Требуют решения");
    private List<JsonNode> brackets=List.of();
    private final ComboBox<String> filter=combo(List.of(""),s->s.isEmpty()?"Все дисциплины":s,"");
    private final TextField search=text("");
    private final CheckBox singles=new CheckBox("Одиночные");
    private final Label summary=label("","muted");
    private final Button refresh,create,approveReady;
    private Setup setup;
    private List<Group> all=List.of();

    public TotalPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired){
        super(api,dark,busy,expired);
        refresh=button("Обновить",false,this::reload);approveReady=button("Утвердить готовые",true,this::approveVisible);
        create=button("+ Категория",false,this::create);
        create.setTooltip(new Tooltip("Создать категорию из выбранных спортсменов (Ctrl — несколько)"));
        filter.setPrefWidth(172);search.setPromptText("Категория или ФИО");search.setPrefWidth(190);
        summary.setTooltip(new Tooltip("○ Не утверждена · ✓ Утверждена · #N Пулька сформирована · ▶ В процессе · ✓ #N Завершена · ✓✓ #N Сдана · ! Требует внимания"));
        groups.getSelectionModel().selectedItemProperty().addListener((o,a1,b1)->renderMembers());
        members.getSelectionModel().selectedItemProperty().addListener((o,a1,b1)->{actions();if(!selectingMembers)updateCardSelection();});
        filter.valueProperty().addListener((o,a1,b1)->render());search.textProperty().addListener((o,a1,b1)->render());singles.selectedProperty().addListener((o,a1,b1)->render());problems.selectedProperty().addListener((o,a1,b1)->render());
        agesFilter.valueProperty().addListener((o,a1,b1)->render());sexFilter.valueProperty().addListener((o,a1,b1)->render());
        var filters=new FlowPane(8,7,filter,agesFilter,sexFilter,search,singles,problems);
        cards.setHgap(10);cards.setVgap(10);cards.setMinWidth(0);cards.setMaxWidth(Double.MAX_VALUE);
        cardsScroll.setMinHeight(100);
        cardsScroll.setOnDragOver(e->{if(singleDrop(e.getDragboard().getString())!=null){e.acceptTransferModes(TransferMode.MOVE);if(!cardsScroll.getStyleClass().contains("drop-new-category"))cardsScroll.getStyleClass().add("drop-new-category");}e.consume();});
        cardsScroll.setOnDragExited(e->cardsScroll.getStyleClass().remove("drop-new-category"));
        cardsScroll.setOnDragDropped(e->{var p=singleDrop(e.getDragboard().getString());cardsScroll.getStyleClass().remove("drop-new-category");e.setDropCompleted(p!=null);e.consume();if(p!=null)javafx.application.Platform.runLater(()->createSingle(p));});cardsScroll.viewportBoundsProperty().addListener((o,a1,b1)->{
            int columns=Math.max(1,Math.min(4,(int)((b1.getWidth()+10)/290)));
            if(columns!=cardColumns){cardColumns=columns;renderCards();}
        });
        getChildren().addAll(ru.cus.client.ui.PageHeading.align(row(label("Категории","page-title"),space(),refresh,create,approveReady)),
            filters,summary,cardsScroll,notice);
        VBox.setVgrow(cardsScroll,Priority.ALWAYS);actions();
    }
    private void renderCards(){
        cards.getChildren().clear();cards.getColumnConstraints().clear();cardNodes.clear();personNodes.clear();
        for(int i=0;i<cardColumns;i++){ColumnConstraints c=new ColumnConstraints();c.setPercentWidth(100.0/cardColumns);c.setMinWidth(0);c.setHgrow(Priority.ALWAYS);c.setFillWidth(true);cards.getColumnConstraints().add(c);}
        var visible=groups.getItems();
        if(visible.isEmpty())cards.add(wrap("Нет категорий по выбранным фильтрам.","muted"),0,0,cardColumns,1);
        int row=0,col=0;String lastDiscipline=null;
        for(int i=0;i<visible.size();i++){
            Group g=visible.get(i);
            if(!Objects.equals(lastDiscipline,g.discipline())){
                if(col!=0){row++;col=0;}
                Label section=label(disciplineName(g.discipline()),"discipline-section");cards.add(section,0,row++,cardColumns,1);
                lastDiscipline=g.discipline();
            }
            VBox card=new VBox(6);card.getStyleClass().add("category-card");
            card.setMinWidth(0);card.setMaxWidth(Double.MAX_VALUE);card.setAlignment(Pos.TOP_LEFT);card.setFocusTraversable(true);
            if(g.kind()==Kind.CATEGORY&&g.people().size()==1)card.getStyleClass().add("category-single");
            Node heading=groupItem(g);card.getChildren().add(heading);
            for(Person person:g.people()){
                VBox v=(VBox)personItem(person);v.getStyleClass().add("category-roster-person");v.setMinWidth(0);v.setMaxWidth(Double.MAX_VALUE);v.setFocusTraversable(true);
                v.setOnKeyPressed(e->{if(e.getCode()==KeyCode.ENTER||e.getCode()==KeyCode.SPACE){selectPerson(g,person,e.isControlDown()||e.isShiftDown());e.consume();}});
                personNodes.put(person.entry(),v);card.getChildren().add(v);
            }
            card.setOnMouseClicked(e->{if(e.getButton()==MouseButton.PRIMARY&&!e.isConsumed()){groups.getSelectionModel().select(g);selectedEntries.clear();updateCardSelection();actions();e.consume();}});
            card.setOnKeyPressed(e->{if(e.getCode()==KeyCode.ENTER||e.getCode()==KeyCode.SPACE){groups.getSelectionModel().select(g);selectedEntries.clear();updateCardSelection();actions();e.consume();}});
            installDropTarget(card,g);cardNodes.put(g,card);cards.add(card,col,row);GridPane.setValignment(card,javafx.geometry.VPos.TOP);if(++col==cardColumns){col=0;row++;}
        }
        if(col!=0)row++;
        Label drop=label("+  Новая категория","muted");drop.getStyleClass().add("new-category-zone");drop.setAlignment(Pos.CENTER);drop.setMaxWidth(Double.MAX_VALUE);drop.setMinHeight(46);
        drop.setTooltip(new Tooltip("Перетащите сюда спортсмена, чтобы создать категорию с одним участником"));drop.setOnMouseClicked(e->create());
        cards.add(drop,0,row+(visible.isEmpty()?1:0),cardColumns,1);
        updateCardSelection();
    }
    private Person singleDrop(String payload){
        if(!fresh||busy||payload==null||!payload.startsWith("person:"))return null;
        try{UUID entry=UUID.fromString(payload.substring(7));Group g=groupForEntry(entry);if(g==null||g.kind()==Kind.EXCLUDED||started(g))return null;return g.people().stream().filter(p->entry.equals(p.entry())).findFirst().orElse(null);}catch(IllegalArgumentException ex){return null;}
    }
    private void createSingle(Person p){
        Group g=groupForEntry(p.entry());if(g==null||!confirmChange(g,null))return;
        try{var person=new AthleteBounds(p.athlete().path("age").asInt(),t(p.athlete(),"sex"),t(p.athlete(),"technicalRank"),p.weight().isBlank()?null:new java.math.BigDecimal(p.weight()));
            Parameters params=infer(List.of(person),disciplineCode(g.discipline()),null,g.parameters()==null?null:g.parameters().boutRulesId());
            mutate(()->api.create(new CategoryInput(UUID.fromString(g.discipline()),params,null,List.of(p.entry()))),"Категория создана.");
        }catch(IllegalArgumentException e){message(e.getMessage());}
    }
    private void selectPerson(Group g,Person p,boolean multiple){
        groups.getSelectionModel().select(g);members.getSelectionModel().select(p);
        if(!multiple)selectedEntries.clear();
        if(multiple&&selectedEntries.contains(p.entry()))selectedEntries.remove(p.entry());else selectedEntries.add(p.entry());
        updateCardSelection();actions();
    }
    private void updateCardSelection(){
        Group selected=selected();Person person=members.getSelectionModel().getSelectedItem();
        cardNodes.forEach((g,v)->{v.getStyleClass().remove("category-selected");if(g.equals(selected))v.getStyleClass().add("category-selected");});
        personNodes.forEach((id,v)->{v.getStyleClass().remove("person-selected");if(selectedEntries.contains(id))v.getStyleClass().add("person-selected");});
    }
    private javafx.scene.Node groupItem(Group g){
        Label name=wrap(g.kind()==Kind.CATEGORY?sexShort(g.parameters().sex())+" · "+ages(g.parameters())+" лет":g.name(),"work-item-title");name.setMinWidth(0);HBox.setHgrow(name,Priority.ALWAYS);
        Label count=label(""+g.people().size(),"work-count");count.setTooltip(new Tooltip("Спортсменов: "+g.people().size()));
        HBox heading=row(name,count);heading.setAlignment(Pos.CENTER_LEFT);
        VBox b=new VBox(3,heading);b.setMinWidth(0);
        if(g.kind()==Kind.CATEGORY){
            Label rank=label(ranksLabel(g.parameters()),"category-rank");rank.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(rank,Priority.ALWAYS);
            Label weight=label(isSparring(g.discipline())?shortWeight(g.parameters()):"","category-weight");weight.setVisible(isSparring(g.discipline()));weight.setManaged(weight.isVisible());
            b.getChildren().add(row(rank,weight));
            Label state=WorkflowStatus.category(g.approved(),g.people().size(),bracketFor(g));heading.getChildren().add(1,state);heading.getChildren().add(2,DiplomaMarks.badge(api.tournamentId(),bracketFor(g)));
            if(!started(g)){
                MenuItem approve=new MenuItem("Утвердить"), edit=new MenuItem("Изменить параметры…"),merge=new MenuItem("Объединить с…"),delete=new MenuItem("Удалить категорию…");
                approve.setDisable(g.approved()||g.people().size()<2);
                approve.setOnAction(e->{groups.getSelectionModel().select(g);approve();});
                edit.setOnAction(e->{groups.getSelectionModel().select(g);edit();});
                merge.setOnAction(e->{groups.getSelectionModel().select(g);chooseTarget(g,null,true);});
                delete.setOnAction(e->{groups.getSelectionModel().select(g);remove();});
                ContextMenu menu=new ContextMenu(approve,edit,merge,new SeparatorMenuItem(),delete);
                Button more=button("⋯",false,()->{});more.getStyleClass().add("category-actions");more.setTooltip(new Tooltip("Действия с категорией"));more.setAccessibleText("Действия с категорией");
                more.setOnAction(e->{if(fresh&&!busy){groups.getSelectionModel().select(g);showMenu(menu,more);}});
                heading.getChildren().add(more);
                b.setOnContextMenuRequested(e->{if(fresh&&!busy){showMenu(menu,b,e.getScreenX(),e.getScreenY());e.consume();}});
                b.setOnDragDetected(e->{if(!fresh||busy)return;var db=b.startDragAndDrop(TransferMode.MOVE);var c=new ClipboardContent();c.putString("category:"+g.id());db.setContent(c);e.consume();});
            }
        }
        return b;
    }
    private void installDropTarget(VBox card,Group g){
        card.setOnDragOver(e->{if(dragAllowed(g,e.getDragboard().getString())){e.acceptTransferModes(TransferMode.MOVE);if(!card.getStyleClass().contains("drop-target"))card.getStyleClass().add("drop-target");}e.consume();});
        card.setOnDragExited(e->{card.getStyleClass().remove("drop-target");});
        card.setOnDragDropped(e->{String payload=e.getDragboard().getString();boolean ok=dragAllowed(g,payload);card.getStyleClass().remove("drop-target");e.setDropCompleted(ok);e.consume();if(ok)javafx.application.Platform.runLater(()->drop(g,payload));});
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
        Label name=wrap(fio(p.athlete()),"work-item-title");name.setMinWidth(0);HBox.setHgrow(name,Priority.ALWAYS);
        Label rank=label(rankLabelFor(p),"athlete-rank");rank.setMinWidth(Region.USE_PREF_SIZE);
        HBox heading=row(name,rank);if(!p.reason().isBlank()&&p.warning())heading.getChildren().add(WorkflowStatus.icon("!",p.reason(),"indicator-warning"));
        String weightText=p.weight().isBlank()?"":" · "+p.weight()+" кг";
        Group group=groupForEntry(p.entry());if(group!=null&&!isSparring(group.discipline()))weightText="";
        VBox v=new VBox(2,heading,wrap(t(p.athlete(),"clubName")+" · "+t(p.athlete(),"coachName"),"muted"),wrap(t(p.athlete(),"age")+" лет"+weightText,"muted"));
        if(!p.reason().isBlank())Tooltip.install(v,new Tooltip(p.reason()));
        v.setOnDragDetected(e->{Group g=groupForEntry(p.entry());if(!fresh||busy||g==null||g.kind()==Kind.EXCLUDED||started(g))return;var db=v.startDragAndDrop(TransferMode.MOVE);var c=new ClipboardContent();c.putString("person:"+p.entry());db.setContent(c);e.consume();});
        MenuItem transfer=new MenuItem("Перенести в категорию…"),unassign=new MenuItem("В нераспределённые");
        transfer.setOnAction(e->chooseTarget(groupForEntry(p.entry()),p,false));unassign.setOnAction(e->unassign(groupForEntry(p.entry()),p));
        v.setOnContextMenuRequested(e->{Group g=groupForEntry(p.entry());if(g!=null&&fresh&&!busy&&!started(g)&&g.kind()!=Kind.EXCLUDED){unassign.setDisable(g.kind()!=Kind.CATEGORY);showMenu(new ContextMenu(transfer,unassign),v,e.getScreenX(),e.getScreenY());e.consume();}});
        v.setOnMouseClicked(e->{if(e.getButton()==MouseButton.PRIMARY){
            groups.getItems().stream().filter(g->g.people().stream().anyMatch(x->x.entry().equals(p.entry()))).findFirst().ifPresent(g->selectPerson(g,p,e.isControlDown()||e.isShiftDown()));
            if(e.getClickCount()==2)chooseTarget(groupForEntry(p.entry()),p,false);e.consume();
        }});
        return v;
    }
    private static String rankLabelFor(Person p){String rank=t(p.athlete(),"technicalRank");return ru.cus.client.registry.RegistrationFields.rankLabel(rank.equals("BEGINNER")?"GUP_10":rank);}
    private Integer ageBound(int index){String a=agesFilter.getValue();if(a==null||a.equals("Все возрасты"))return null;String[] parts=a.split("–");return Integer.parseInt(parts[Math.min(index,parts.length-1)]);}
    private boolean ageMatches(Group g){Integer a=ageBound(0),b=ageBound(1);return a==null||g.parameters()!=null&&g.parameters().ageMin()<=b&&g.parameters().ageMax()>=a||g.parameters()==null&&g.people().stream().anyMatch(p->p.athlete().path("age").asInt()>=a&&p.athlete().path("age").asInt()<=b);}
    private boolean personInScope(Person p){return (ageBound(0)==null||p.athlete().path("age").asInt()>=ageBound(0)&&p.athlete().path("age").asInt()<=ageBound(1))&&(sexFilter.getValue()==null||sexFilter.getValue().isBlank()||t(p.athlete(),"sex").equals(sexFilter.getValue()));}
    private JsonNode bracketFor(Group g){return g==null||g.id()==null?null:brackets.stream().filter(b->Objects.equals(uuid(b,"categoryId"),g.id())).findFirst().orElse(null);}
    private boolean started(Group g){var b=bracketFor(g);return b!=null&&!t(b,"status").equals("READY");}
    private boolean confirmChange(Group a,Group b){if((a!=null&&(a.approved()||bracketFor(a)!=null))||(b!=null&&(b.approved()||bracketFor(b)!=null)))return ask("Изменить утверждённые составы?","Текущее утверждение затронутых категорий будет сброшено. Готовые пульки станут устаревшими; их нужно отменить явно перед новой жеребьёвкой. История сохранится.","Продолжить");return true;}
    private boolean problem(Group g){return g.kind()!=Kind.CATEGORY||g.people().size()<2||g.people().stream().anyMatch(Person::warning)||brackets.stream().anyMatch(b->Objects.equals(uuid(b,"categoryId"),g.id())&&!b.path("currentRevision").asBoolean());}
    private String disciplineCode(String d){return setup==null?"":setup.disciplines().stream().filter(n->t(n,"id").equals(d)).map(n->t(n,"code")).findFirst().orElse("");}
    private boolean isSparring(String d){return disciplineCode(d).equals("SPARRING");}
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
            if(!people.isEmpty())next.add(new Group(Kind.CATEGORY,id(cat),t(cat,"disciplineId"),parse(p),people,g.path("approved").asBoolean(),displayName(parse(p),disciplineCode(t(cat,"disciplineId")))));
        }
        for(Kind kind:List.of(Kind.UNASSIGNED,Kind.EXCLUDED)){
            Map<String,List<Person>> map=new LinkedHashMap<>();
            for(JsonNode u:CategoryClient.nodes(n.path(kind==Kind.UNASSIGNED?"unassigned":"excluded"))){
                JsonNode member=u.has("member")?u.path("member"):u;map.computeIfAbsent(t(u,"disciplineId"),x->new ArrayList<>()).add(person(member,t(u,"reason")));
            }
            map.forEach((d,ps)->next.add(new Group(kind,null,d,null,List.copyOf(ps),false,kind==Kind.UNASSIGNED?"Не распределены":"Исключены")));
        }
        selectedEntries.removeIf(entry->next.stream().noneMatch(g->g.people().stream().anyMatch(p->entry.equals(p.entry()))));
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
        renderCards();renderMembers();
    }
    private void renderMembers(){
        Group g=selected();
        selectingMembers=true;members.getItems().setAll(g==null?List.of():g.people());selectingMembers=false;
        actions();updateCardSelection();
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
        Group picked=selectedEntries.stream().map(this::groupForEntry).filter(Objects::nonNull).findFirst().orElse(null);
        JsonNode def=options.stream().filter(d->picked!=null?t(d,"id").equals(picked.discipline()):t(d,"name").equals(filter.getValue())).findFirst().orElse(options.getFirst());
        var choice=combo(options,d->t(d,"name"),def);
        Set<UUID> chosen=new LinkedHashSet<>(selectedEntries);
        TextField find=text("");find.setPromptText("ФИО или клуб");
        var sex=combo(List.of("MALE","FEMALE"),CategoryForms::sexName,null);
        sex.setPromptText("Пол категории для смешанного состава");sex.setMaxWidth(Double.MAX_VALUE);
        ComboBox<JsonNode> bout=combo(List.of(),b->b.isNull()?"По умолчанию":t(b,"name"),null);bout.setMaxWidth(Double.MAX_VALUE);
        VBox entries=new VBox(4);ScrollPane roster=scroll(entries);roster.setPrefViewportHeight(285);roster.setMinHeight(150);
        Label preview=wrap("","section-title"),error=wrap("","work-warning"),count=label("","muted");
        ButtonType ok=new ButtonType("Создать категорию",ButtonBar.ButtonData.OK_DONE);
        Dialog<CategoryInput> chooser=new Dialog<>();StyledDialogs.style(chooser,this,dark.getAsBoolean());chooser.setTitle("Новая категория");chooser.setResizable(true);
        chooser.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL,ok);((Button)chooser.getDialogPane().lookupButton(ok)).getStyleClass().add("primary-button");
        CategoryInput[] result={null};
        Supplier<List<Person>> candidates=()->all.stream().filter(g->g.discipline().equals(t(choice.getValue(),"id"))&&g.kind()!=Kind.EXCLUDED&&!started(g)).flatMap(g->g.people().stream()).toList();
        Supplier<List<Person>> selected=()->candidates.get().stream().filter(p->chosen.contains(p.entry())).toList();
        Runnable previewUpdate=()->{
            var persons=selected.get();String code=t(choice.getValue(),"code");count.setText("Выбрано: "+persons.size());
            boolean mixed=persons.stream().map(p->t(p.athlete(),"sex")).distinct().count()>1;
            sex.setVisible(mixed);sex.setManaged(mixed);
            boolean spar=code.equals("SPARRING");bout.setVisible(spar);bout.setManaged(spar);
            try{
                var bounds=persons.stream().map(p->new AthleteBounds(p.athlete().path("age").asInt(),t(p.athlete(),"sex"),t(p.athlete(),"technicalRank"),p.weight().isBlank()?null:new java.math.BigDecimal(p.weight()))).toList();
                var param=infer(bounds,code,sex.getValue(),bout.getValue()==null||bout.getValue().isNull()?null:id(bout.getValue()));
                result[0]=new CategoryInput(id(choice.getValue()),param,null,persons.stream().map(Person::entry).toList());
                preview.setText(param.name());error.setText(mixed?"Смешанный состав: выбранный пол применяется к категории.":"");
            }catch(RuntimeException e){result[0]=null;preview.setText("Параметры будут рассчитаны по выбранным спортсменам");error.setText(persons.isEmpty()?"":e.getMessage());}
            chooser.getDialogPane().lookupButton(ok).setDisable(result[0]==null);
        };
        Runnable render=()->{
            entries.getChildren().clear();String q=ru.cus.client.registry.RegistrationFields.norm(find.getText());
            for(Person p:candidates.get()){
                if(!ru.cus.client.registry.RegistrationFields.norm(fio(p.athlete())+" "+t(p.athlete(),"clubName")).contains(q))continue;
                CheckBox check=new CheckBox();check.setSelected(chosen.contains(p.entry()));check.setAccessibleText(fio(p.athlete()));
                VBox desc=item(fio(p.athlete()),t(p.athlete(),"clubName")+" · "+t(p.athlete(),"age")+" лет · "+ru.cus.client.registry.RegistrationFields.rankLabel(t(p.athlete(),"technicalRank"))+(isSparring(t(choice.getValue(),"id"))&&!p.weight().isBlank()?" · "+p.weight()+" кг":""));
                HBox.setHgrow(desc,Priority.ALWAYS);HBox line=row(check,desc);line.getStyleClass().add("draw-roster-row");
                check.selectedProperty().addListener((o,old,now)->{if(now)chosen.add(p.entry());else chosen.remove(p.entry());previewUpdate.run();});
                desc.setOnMouseClicked(e->check.setSelected(!check.isSelected()));entries.getChildren().add(line);
            }
            if(entries.getChildren().isEmpty())entries.getChildren().add(label("Нет доступных спортсменов","muted"));previewUpdate.run();
        };
        Runnable profiles=()->{
            var list=new ArrayList<JsonNode>();list.add(com.fasterxml.jackson.databind.node.NullNode.getInstance());
            setup.bouts().stream().filter(b->t(b,"disciplineId").equals(t(choice.getValue(),"id"))).forEach(list::add);
            var ids=selected.get().stream().map(p->groupForEntry(p.entry())).filter(g->g!=null&&g.parameters()!=null).map(g->g.parameters().boutRulesId()).distinct().toList();
            bout.getItems().setAll(list);bout.setValue(ids.size()==1&&ids.getFirst()!=null?list.stream().filter(b->!b.isNull()&&id(b).equals(ids.getFirst())).findFirst().orElse(list.getFirst()):list.getFirst());
        };
        choice.valueProperty().addListener((o,a,b)->{chosen.clear();sex.setValue(null);profiles.run();render.run();});
        sex.valueProperty().addListener((o,a,b)->previewUpdate.run());bout.valueProperty().addListener((o,a,b)->previewUpdate.run());find.textProperty().addListener((o,a,b)->render.run());
        VBox body=new VBox(8,choice,find,roster,count,preview,sex,bout,error);body.setPrefWidth(560);chooser.getDialogPane().setContent(body);chooser.getDialogPane().setPrefWidth(600);
        profiles.run();render.run();
        chooser.setResultConverter(b->b==ok?result[0]:null);dialogOpen=true;CategoryInput input;try{input=chooser.showAndWait().orElse(null);}finally{dialogOpen=false;}
        if(input!=null){
            boolean historic=input.entryIds().stream().map(this::groupForEntry).anyMatch(g->g!=null&&(g.approved()||bracketFor(g)!=null));
            if(historic&&!ask("Изменить утверждённые составы?","Составы затронутых категорий будут пересчитаны, прежние пульки станут устаревшими.","Продолжить"))return;
            selectedEntries.clear();mutate(()->api.create(input),"Категория создана.");
        }
    }
    private void edit(){
        Group g=selected();if(g==null)return;
        if(!confirmChange(g,null))return;
        var data=CategoryForms.edit(this,"Изменить категорию",discipline(g.discipline()),g.parameters(),setup.bouts(),true);
        if(data!=null)mutate(()->api.edit(g.id(),new CategoryInput(UUID.fromString(g.discipline()),data.parameters(),data.reason())),"Категория изменена.");
    }
    private void chooseTarget(Group source,Person person,boolean merging){
        if(!fresh||busy||source==null||started(source)||source.kind()==Kind.EXCLUDED||(!merging&&person==null)||merging&&source.id()==null)return;
        var candidates=all.stream().filter(g->g.kind()==Kind.CATEGORY&&g.discipline().equals(source.discipline())&&!Objects.equals(g.id(),source.id())&&!started(g));
        Person reference=person!=null?person:source.people().stream().findFirst().orElse(null);
        var targets=(reference==null?candidates:candidates.sorted(Comparator.comparingDouble(g->distance(reference,g)))).toList();
        if(targets.isEmpty()){message("Нет другой доступной категории этой дисциплины.");return;}
        targetDialog(source,person,merging,targets,null);
    }
    private void transfer(Group source,Group target,Person person,boolean merging){
        if(!fresh||busy||started(source)||started(target))return;
        if(!merging){if(confirmChange(source,target))mutate(()->api.assign(person.entry(),new AssignmentInput(target.id(),null)),"Спортсмен перенесён.");return;}
        targetDialog(source,person,true,List.of(target),target);
    }
    private void targetDialog(Group source,Person person,boolean merging,List<Group> targets,Group fixed){
        Dialog<ButtonType> d=new Dialog<>();StyledDialogs.style(d,this,dark.getAsBoolean());d.setTitle(merging?"Объединить категории":"Перенести спортсмена");d.setResizable(true);
        var choice=combo(targets,g->g.name()+" · "+g.people().size(),fixed==null?targets.getFirst():fixed);choice.setMaxWidth(Double.MAX_VALUE);choice.setDisable(fixed!=null);
        Label combinedName=wrap("","section-title");combinedName.setManaged(merging);combinedName.setVisible(merging);
        TextArea why=new TextArea();why.setPromptText("Комментарий (необязательно)");why.setPrefRowCount(2);why.setWrapText(true);
        Label differences=wrap("","work-warning"),details=wrap("","muted"),error=wrap("","work-warning");
        VBox targetRoster=new VBox(5);ScrollPane roster=scroll(targetRoster);roster.setPrefViewportHeight(190);roster.setMinHeight(100);
        Label from=wrap(source.name()+(merging?" · "+source.people().size():" · "+fio(person.athlete())),"work-item-title");
        Runnable update=()->{Group target=choice.getValue();if(target==null)return;
            Parameters merged=merging?combinedRange(target.parameters(),source.parameters(),isSparring(target.discipline())):target.parameters();
            Group resulting=new Group(Kind.CATEGORY,target.id(),target.discipline(),merged,target.people(),false,merged.name());
            combinedName.setText(displayName(merged,disciplineCode(target.discipline())));targetRoster.getChildren().setAll(target.people().stream().map(p->item(fio(p.athlete()),t(p.athlete(),"clubName")+" · "+p.weight())).toList());
            if(target.people().isEmpty())targetRoster.getChildren().add(label("Нет участников","muted"));
            var moving=merging?source.people():List.of(person);var stream=java.util.stream.Stream.concat(moving.stream(),merging?target.people().stream():java.util.stream.Stream.empty());
            var diffs=stream.map(p->mismatch(p,resulting)).filter(x->!x.isBlank()).toList();differences.setText(String.join("\n",diffs));differences.setVisible(!diffs.isEmpty());differences.setManaged(!diffs.isEmpty());
            why.setVisible(!diffs.isEmpty());why.setManaged(!diffs.isEmpty());
            details.setText("После переноса: "+(moving.size()+target.people().size())+" спортсменов"+(merging?". Исходная категория будет удалена.": "")+(merging&&!Objects.equals(source.parameters().boutRulesId(),target.parameters().boutRulesId())?"\nРегламент боя — из целевой категории.":""));
        };
        choice.valueProperty().addListener((o,a,b)->update.run());update.run();
        VBox body=new VBox(8,from,label("В категорию","muted"),choice,combinedName,details,roster,differences,why,error);body.setPrefWidth(530);
        ScrollPane content=scroll(body);content.setPrefViewportHeight(405);d.getDialogPane().setContent(content);d.getDialogPane().setPrefWidth(570);
        ButtonType ok=new ButtonType(merging?"Объединить":"Перенести",ButtonBar.ButtonData.OK_DONE);d.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL,ok);((Button)d.getDialogPane().lookupButton(ok)).getStyleClass().add("primary-button");
        dialogOpen=true;boolean accepted;try{accepted=d.showAndWait().filter(ok::equals).isPresent();}finally{dialogOpen=false;}
        if(!accepted)return;Group target=choice.getValue();if(!confirmChange(source,target))return;
        String reason=why.isManaged()?ru.cus.client.registry.RegistrationFields.nullable(why.getText()):null;
        if(merging){Parameters p=combinedRange(target.parameters(),source.parameters(),isSparring(target.discipline()));Parameters merged=titled(p,disciplineCode(target.discipline()));mutate(()->api.merge(target.id(),new MergeInput(List.of(source.id()),merged,reason)),"Категории объединены.");}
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
        if(ask("Удалить категорию?","«"+g.name()+"» исчезнет из категорий. "+(g.people().isEmpty()?"":"Участники ("+g.people().size()+") останутся в реестре и перейдут в нераспределённые."),"Удалить"))mutate(()->api.remove(g.id()),"Категория удалена.");
    }
    private List<Group> readyVisible(){return groups.getItems().stream().filter(g->g.kind()==Kind.CATEGORY&&!g.approved()&&!started(g)&&g.people().size()>=2&&g.people().stream().noneMatch(Person::warning)).toList();}
    private void approveVisible(){
        List<Group> ready=readyVisible();if(!fresh||busy||ready.isEmpty())return;
        if(!ask("Утвердить "+ready.size()+" категорий?","Только видимые категории с двумя и более допущенными участниками без отклонений. Остальные останутся для ручной проверки.","Утвердить"))return;
        mutate(()->api.approveBatch(ready.stream().map(Group::id).toList()),"Утверждено категорий: "+ready.size()+".");
    }
    private void approve(){
        Group g=selected();if(g==null||g.id()==null||g.approved()||g.people().size()<2||started(g))return;
        if(g.people().stream().anyMatch(Person::warning)&&!ask("Утвердить категорию?","Есть отклонения от параметров. Проверьте состав.","Утвердить"))return;
        mutate(()->api.approve(g.id(),new ApprovalInput(null)),"Категория утверждена.");
    }
    private void mutate(Supplier<CompletableFuture<JsonNode>> operation,String info){run(()->operation.get().thenCompose(v->api.total().thenCombine(api.brackets(false),(n,b)->new Object[]{n,b})),v->{brackets=(List<JsonNode>)v[1];apply((JsonNode)v[0],false);message(info);},true);}
    @Override protected void actions(){
        if(refresh==null)return;boolean ok=fresh&&!busy;
        refresh.setDisable(busy);create.setDisable(!ok);create.setText("+ Категория"+(selectedEntries.size()>1?" ("+selectedEntries.size()+")":""));
        int ready=readyVisible().size();approveReady.setText("Утвердить готовые"+(ready>0?" ("+ready+")":""));approveReady.setDisable(!ok||ready==0);
    }
}
