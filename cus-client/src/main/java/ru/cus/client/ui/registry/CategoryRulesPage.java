package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import ru.cus.client.api.CategoryClient;
import ru.cus.client.api.CategoryClient.*;
import java.util.*;
import java.util.function.*;
import java.math.BigDecimal;
import static ru.cus.client.ui.registry.RegistryUi.*;
import static ru.cus.client.ui.registry.CategoryForms.*;
import static ru.cus.client.ui.registry.WorkflowUi.*;
import static ru.cus.client.registry.RegistrationFields.*;

public final class CategoryRulesPage extends CategoryPage {
    private final ComboBox<JsonNode> discipline=combo(List.of(),n->t(n,"name"),null);
    private final List<Parameters> draft=new ArrayList<>();
    private final VBox catalog=new VBox(9),editor=new VBox(7);
    private final Label count=label("","muted"),selection=wrap("","section-title");
    private final Button save,refresh,bout,add,remove,apply;
    private final TextField name=text(""),ageMin=text(""),ageMax=text(""),bounds=text(""),lower=text(""),upper=text("");
    private final ComboBox<String> sex=combo(List.of("MALE","FEMALE"),CategoryForms::sexName,"MALE");
    private final ComboBox<String> rankMin=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,"GUP_10");
    private final ComboBox<String> rankMax=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,"GUP_9");
    private final ComboBox<JsonNode> profile=combo(List.of(),n->n.isNull()?"Не задан":t(n,"name"),null);
    private final CheckBox openEnd=new CheckBox("Добавить категорию свыше последней границы");
    private final VBox weightFields,profileFields,rangeFields;
    private final VBox rankRows=new VBox(3);
    private final List<RankRow> extraRanks=new ArrayList<>();
    private final Button addRank=button("+ Диапазон квалификации",false,this::addRank);
    private record RankRow(ComboBox<String> min,ComboBox<String> max,HBox node){}
    private final CheckBox customRange=new CheckBox("Один произвольный диапазон веса");
    private Setup setup;private Parameters selected;private boolean dirty,switching,readOnly;
    public CategoryRulesPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired){this(api,dark,busy,expired,false);}
    public CategoryRulesPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,boolean readOnly){
        super(api,dark,busy,expired);this.readOnly=readOnly;
        discipline.setPrefWidth(200);save=button("Сохранить положение",true,this::save);refresh=button("Обновить",false,this::reload);bout=button("Регламент боя",false,this::createBout);
        add=button("Новая группа",false,()->choose(null));remove=button("Удалить правило",false,()->{if(selected!=null){draft.remove(selected);dirty=true;choose(null);render();}});
        apply=button("Добавить правила",true,this::applyEditor);
        name.setPromptText("Автоматически по полу, возрасту и квалификации");ageMin.setPromptText("От");ageMax.setPromptText("До");bounds.setPromptText("24; 26; 30; 35");
        HBox age=row(ageMin,ageMax);HBox.setHgrow(ageMin,Priority.ALWAYS);HBox.setHgrow(ageMax,Priority.ALWAYS);
        HBox rank=row(rankMin,rankMax);rankMin.setMinWidth(0);rankMax.setMinWidth(0);rankMin.setMaxWidth(Double.MAX_VALUE);rankMax.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(rankMin,Priority.ALWAYS);HBox.setHgrow(rankMax,Priority.ALWAYS);
        rankRows.getChildren().add(rank);
        addRank.setMaxWidth(Double.MAX_VALUE);addRank.getStyleClass().add("rank-add");
        lower.setPromptText("Без нижней границы");upper.setPromptText("Без верхней границы");
        rangeFields=new VBox(4,label("Вес свыше, кг","muted"),lower,label("Вес до (включительно), кг","muted"),upper);
        weightFields=new VBox(4,label("Верхние границы веса, кг","muted"),bounds,openEnd,wrap("Список через точку с запятой: до первой границы, затем свыше предыдущей до следующей.","muted"));
        profileFields=new VBox(4,label("Регламент боя","muted"),profile);
        editor.getChildren().addAll(selection,new VBox(4,label("Название группы (необязательно)","muted"),name),new VBox(4,label("Пол","muted"),sex),new VBox(4,label("Возраст, включительно","muted"),age),new VBox(4,label("Квалификация от / до","muted"),rankRows,addRank),customRange,weightFields,rangeFields,profileFields);
        VBox left=new VBox(8,row(label("Правила","section-title"),space(),add),scroll(catalog));
        VBox right=new VBox(8,scroll(surface(editor)),row(apply,space(),remove));right.setMinWidth(300);right.setPrefWidth(390);left.setMinWidth(250);
        SplitPane split=new SplitPane(left,right);split.setDividerPositions(.57);VBox.setVgrow(split,Priority.ALWAYS);
        getChildren().addAll(ru.cus.client.ui.PageHeading.align(row(label("Положение","page-title"),space(),refresh,save)),row(discipline,space(),count,bout),split,notice);
        discipline.valueProperty().addListener((o,old,n)->{if(switching||Objects.equals(old,n))return;if(dirty&&!ask("Сменить дисциплину?","Несохранённые изменения положения будут сброшены.","Сменить")){switching=true;discipline.setValue(old);switching=false;return;}display();});
        if(readOnly){editor.setDisable(true);save.setVisible(false);save.setManaged(false);add.setVisible(false);add.setManaged(false);bout.setVisible(false);bout.setManaged(false);}
        customRange.selectedProperty().addListener((o,a,b)->updateWeightFields());choose(null);actions();
    }
    private boolean sparring(){return t(discipline.getValue(),"code").equals("SPARRING");}
    @Override public void reload(){if(dirty&&!ask("Обновить положение?","Несохранённые изменения будут сброшены.","Обновить"))return;run(api::setup,this::load,false);}
    private void load(Setup s){
        String prev=t(discipline.getValue(),"id");setup=s;fresh=true;switching=true;
        var ds=s.disciplines().stream().filter(d->d.path("enabled").asBoolean()&&List.of("TUL","SPARRING").contains(t(d,"code"))).toList();
        discipline.getItems().setAll(ds);discipline.setValue(ds.stream().filter(d->t(d,"id").equals(prev)).findFirst().orElse(ds.isEmpty()?null:ds.getFirst()));switching=false;display();
    }
    private void display(){
        dirty=false;draft.clear();if(setup!=null&&discipline.getValue()!=null)setup.rules().stream().filter(n->t(n,"disciplineId").equals(t(discipline.getValue(),"id"))).map(CategoryForms::parse).forEach(draft::add);
        var profiles=new ArrayList<JsonNode>();profiles.add(com.fasterxml.jackson.databind.node.NullNode.getInstance());if(setup!=null)setup.bouts().stream().filter(n->t(n,"disciplineId").equals(t(discipline.getValue(),"id"))).forEach(profiles::add);profile.getItems().setAll(profiles);
        choose(null);render();message("");
    }
    private void choose(Parameters p){
        selected=p;
        for(var extra:extraRanks)rankRows.getChildren().remove(extra.node());extraRanks.clear();
        addRank.setVisible(p==null&&!readOnly);addRank.setManaged(addRank.isVisible());
        selection.setText(p==null?"Новая группа положения":"Правило категории");
        name.setText(p==null?"":p.name());sex.setValue(p==null?"MALE":p.sex());ageMin.setText(p==null?"":String.valueOf(p.ageMin()));ageMax.setText(p==null?"":String.valueOf(p.ageMax()));rankMin.setValue(p==null?"GUP_10":p.rankMin());rankMax.setValue(p==null?"GUP_9":p.rankMax());
        bounds.setText("");lower.setText(p==null?"":num(p.weightMin()));upper.setText(p==null?"":num(p.weightMax()));openEnd.setSelected(false);customRange.setSelected(p!=null);
        profile.setValue(profile.getItems().stream().filter(n->!n.isNull()&&p!=null&&Objects.equals(id(n),p.boutRulesId())).findFirst().orElse(profile.getItems().isEmpty()?null:profile.getItems().getFirst()));
        // Existing individual ranges use the precise range editor; batch generator is for new groups.
        updateWeightFields();
        apply.setText(p==null?"Добавить правила":"Применить изменения");actions();
    }
    private void updateWeightFields(){
        boolean spar=sparring(),single=selected!=null||customRange.isSelected();
        customRange.setVisible(spar&&selected==null);customRange.setManaged(customRange.isVisible());
        weightFields.setVisible(spar&&!single);weightFields.setManaged(weightFields.isVisible());
        rangeFields.setVisible(spar&&single);rangeFields.setManaged(rangeFields.isVisible());
        profileFields.setVisible(spar);profileFields.setManaged(spar);
    }
    private void render(){
        catalog.getChildren().clear();
        var ordered=draft.stream().sorted(Comparator.comparingInt(Parameters::ageMin).thenComparingInt(Parameters::ageMax).thenComparing(Parameters::sex).thenComparingInt(p->rankLevel(p.rankMin())).thenComparing(Parameters::weightMin,Comparator.nullsFirst(Comparator.naturalOrder()))).toList();
        Map<String,List<Parameters>> groups=new LinkedHashMap<>();
        for(var p:ordered)groups.computeIfAbsent(ages(p)+" лет · "+sexName(p.sex())+" · "+ranksLabel(p),k->new ArrayList<>()).add(p);
        groups.forEach((key,ps)->{
            VBox group=surface(wrap(key,"section-title"));
            for(var p:ps){Button entry=button(p.name(),false,()->choose(p));entry.setTooltip(new Tooltip(sparring()?weights(p):p.name()));entry.setWrapText(true);entry.setMaxWidth(Double.MAX_VALUE);entry.setAlignment(javafx.geometry.Pos.CENTER_LEFT);entry.getStyleClass().add("work-rule");group.getChildren().add(entry);}
            catalog.getChildren().add(group);
        });
        if(draft.isEmpty())catalog.getChildren().add(wrap("Добавьте возрастную и квалификационную группу из положения соревнований.","muted"));actions();
    }
    private void addRank(){
        if(selected!=null||extraRanks.size()>=19)return;
        String previous=extraRanks.isEmpty()?rankMax.getValue():extraRanks.getLast().max().getValue();
        var values=ranks().stream().filter(r->!r.equals("BEGINNER")).toList();
        int at=Math.min(values.size()-1,Math.max(0,values.indexOf(previous)+1));
        var min=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,values.get(at));
        var max=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,values.get(Math.min(values.size()-1,at+1)));
        for(var c:List.of(min,max)){c.setMinWidth(0);c.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(c,Priority.ALWAYS);}
        HBox line=row(min,max);final RankRow entry=new RankRow(min,max,line);
        Button delete=button("×",false,()->{extraRanks.remove(entry);rankRows.getChildren().remove(line);});delete.setTooltip(new Tooltip("Удалить диапазон"));line.getChildren().add(delete);
        extraRanks.add(entry);rankRows.getChildren().add(line);
    }
    private void applyEditor(){
        try{
            int a=intField(ageMin.getText(),"Возраст от",0,120),b=intField(ageMax.getText(),"Возраст до",0,120);
            List<RankBand> rs=new ArrayList<>();rs.add(new RankBand(rankMin.getValue(),rankMax.getValue()));for(var extra:extraRanks)rs.add(new RankBand(extra.min().getValue(),extra.max().getValue()));
            UUID profileId=profile.getValue()==null||profile.getValue().isNull()?null:id(profile.getValue());
            List<WeightBand> ws=!sparring()?List.of(new WeightBand(null,null)):(selected!=null||customRange.isSelected())?List.of(new WeightBand(weight(lower.getText()),weight(upper.getText()))):weightsFromBounds(bounds.getText(),openEnd.isSelected());
            List<Parameters> newRules=crossRules(name.getText().strip(),sex.getValue(),a,b,rs,ws,sparring()?profileId:null,sparring());
            if(selected!=null){replaceSelected(newRules.getFirst());return;}
            var next=new ArrayList<>(draft);next.addAll(newRules);validate(next);draft.addAll(newRules);dirty=true;render();message("Добавлено правил: "+rs.size()+" × "+ws.size()+" = "+newRules.size()+". Сохраните положение.");
        }catch(IllegalArgumentException ex){message(ex.getMessage());}
    }
    private void replaceSelected(Parameters p){try{var next=new ArrayList<>(draft);next.set(next.indexOf(selected),p);validate(next);draft.clear();draft.addAll(next);dirty=true;choose(p);render();message("Правило изменено. Сохраните положение.");}catch(IllegalArgumentException e){message(e.getMessage());}}
    private void validate(List<Parameters> list){if(list.size()>2000)throw new IllegalArgumentException("Не более 2000 правил на дисциплину.");for(int i=0;i<list.size();i++){if(list.get(i).name().length()>300)throw new IllegalArgumentException("Слишком длинное название.");for(int j=0;j<i;j++)if(overlap(list.get(i),list.get(j)))throw new IllegalArgumentException("Пересечение: "+list.get(i).name()+" / "+list.get(j).name());}}
    private void save(){
        if(!dirty||!fresh)return;var list=List.copyOf(draft);try{validate(list);}catch(IllegalArgumentException e){message(e.getMessage());return;}
        UUID d=id(discipline.getValue());var original=setup.rules().stream().filter(n->t(n,"disciplineId").equals(d.toString())).map(RegistryUi::id).collect(java.util.stream.Collectors.toSet());
        run(()->api.setup().thenCompose(current->{var now=current.rules().stream().filter(n->t(n,"disciplineId").equals(d.toString())).map(RegistryUi::id).collect(java.util.stream.Collectors.toSet());if(!original.equals(now))return java.util.concurrent.CompletableFuture.failedFuture(new IllegalArgumentException("Положение изменилось на сервере. Обновите список."));return api.replace(d,new RuleSet(list)).thenCompose(v->api.generate(d,null,null,null)).thenCompose(v->api.setup());}),s->{load(s);message("Положение сохранено. Автоматические составы обновлены; ручные решения сохранены.");},true);
    }
    private void createBout(){
        if(dirty){message("Сначала сохраните положение.");return;}
        Form f=new Form();TextField n=text(""),r=text("2"),duration=text("120"),pause=text("60");f.add("Название",n);f.add("Раундов",r);f.add("Раунд, сек",duration);f.add("Перерыв, сек",pause);
        var input=modal("Регламент боя",f,()->new BoutInput(required(n.getText(),"название"),new BoutParameters(intField(r.getText(),"Раундов",1,20),intField(duration.getText(),"Раунд",1,3600),intField(pause.getText(),"Перерыв",0,3600))));
        if(input!=null)run(()->api.createBout(id(discipline.getValue()),input).thenCompose(v->api.setup()),s->{load(s);message("Регламент создан.");},true);
    }
    @Override protected void actions(){if(save==null)return;boolean ok=fresh&&!busy&&discipline.getValue()!=null&&!readOnly;save.setDisable(!ok||!dirty);add.setDisable(!ok);remove.setDisable(!ok||selected==null);apply.setDisable(!ok);bout.setDisable(!ok||!sparring());refresh.setDisable(busy);count.setText(draft.size()+" правил"+(dirty?" · Не сохранено":""));}
    @Override public boolean canLeave(){return super.canLeave()&&(!dirty||ask("Выйти из положения?","Несохранённые изменения будут сброшены.","Выйти"));}
}
