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
    private final VBox catalog=new VBox(12),editor=new VBox(12);
    private final Label count=label("","muted"),selection=wrap("","section-title");
    private final Button save,refresh,bout,add,remove,apply;
    private final TextField name=text(""),ageMin=text(""),ageMax=text(""),bounds=text(""),lower=text(""),upper=text("");
    private final ComboBox<String> sex=combo(List.of("MALE","FEMALE"),CategoryForms::sexName,"MALE");
    private final ComboBox<String> rankMin=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,"GUP_10");
    private final ComboBox<String> rankMax=combo(ranks(),ru.cus.client.registry.RegistrationFields::rankLabel,"GUP_9");
    private final ComboBox<JsonNode> profile=combo(List.of(),n->n.isNull()?"Не задан":t(n,"name"),null);
    private final CheckBox openEnd=new CheckBox("Добавить категорию свыше последней границы");
    private final VBox weightFields,profileFields,rangeFields;
    private final CheckBox customRange=new CheckBox("Один произвольный диапазон");
    private Setup setup;private Parameters selected;private boolean dirty,switching,readOnly;
    public CategoryRulesPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired){this(api,dark,busy,expired,false);}
    public CategoryRulesPage(CategoryClient api,BooleanSupplier dark,Consumer<Boolean> busy,Runnable expired,boolean readOnly){
        super(api,dark,busy,expired);this.readOnly=readOnly;
        discipline.setPrefWidth(200);save=button("Сохранить положение",true,this::save);refresh=button("Обновить",false,this::reload);bout=button("Регламент боя",false,this::createBout);
        add=button("Новая группа",false,()->choose(null));remove=button("Удалить правило",false,()->{if(selected!=null){draft.remove(selected);dirty=true;choose(null);render();}});
        apply=button("Добавить правила",true,this::applyEditor);
        name.setPromptText("Автоматически по полу, возрасту и квалификации");ageMin.setPromptText("От");ageMax.setPromptText("До");bounds.setPromptText("24; 26; 30; 35");
        HBox age=row(ageMin,ageMax);HBox.setHgrow(ageMin,Priority.ALWAYS);HBox.setHgrow(ageMax,Priority.ALWAYS);
        HBox rank=row(rankMin,rankMax);HBox.setHgrow(rankMin,Priority.ALWAYS);HBox.setHgrow(rankMax,Priority.ALWAYS);
        lower.setPromptText("Без нижней границы");upper.setPromptText("Без верхней границы");
        rangeFields=new VBox(4,label("Вес свыше, кг","muted"),lower,label("Вес до (включительно), кг","muted"),upper);
        weightFields=new VBox(4,label("Верхние границы веса, кг","muted"),bounds,openEnd,wrap("Список через точку с запятой: до первой границы, затем свыше предыдущей до следующей.","muted"));
        profileFields=new VBox(4,label("Регламент боя","muted"),profile);
        editor.getChildren().addAll(selection,new VBox(4,label("Название группы (необязательно)","muted"),name),new VBox(4,label("Пол","muted"),sex),new VBox(4,label("Возраст, включительно","muted"),age),new VBox(4,label("Квалификация от / до","muted"),rank),customRange,weightFields,rangeFields,profileFields);
        VBox left=new VBox(8,row(label("Положение","section-title"),space(),add),scroll(catalog));
        VBox right=new VBox(8,scroll(surface(editor)),row(apply,space(),remove));right.setMinWidth(330);right.setPrefWidth(390);
        SplitPane split=new SplitPane(left,right);split.setDividerPositions(.57);VBox.setVgrow(split,Priority.ALWAYS);
        getChildren().addAll(row(label("Положение","section-title"),space(),refresh,save),row(discipline,space(),count,bout),split,notice);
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
        selected=p;selection.setText(p==null?"Новая группа положения":"Правило категории");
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
    private void applyEditor(){
        try{
            int a=intField(ageMin.getText(),"Возраст от",0,120),b=intField(ageMax.getText(),"Возраст до",0,120);
            if(a>b||rankLevel(rankMin.getValue())>rankLevel(rankMax.getValue()))throw new IllegalArgumentException("Проверьте границы возраста и квалификации.");
            String n=name.getText().strip();if(n.isBlank())n=sexShort(sex.getValue())+", "+a+(a==b?"":"–"+b)+" лет · "+rankLabel(rankMin.getValue())+(rankMin.getValue().equals(rankMax.getValue())?"":" — "+rankLabel(rankMax.getValue()));UUID profileId=profile.getValue()==null||profile.getValue().isNull()?null:id(profile.getValue());
            List<Parameters> newRules=new ArrayList<>();
            if(sparring()&&(selected!=null||customRange.isSelected())){
                BigDecimal lo=weight(lower.getText()),hi=weight(upper.getText());if(lo!=null&&hi!=null&&lo.compareTo(hi)>=0)throw new IllegalArgumentException("Проверьте границы веса.");
                newRules.add(new Parameters(n,sex.getValue(),a,b,rankMin.getValue(),rankMax.getValue(),lo,hi,profileId));
            }else if(sparring()){
                BigDecimal lo=null;String raw=bounds.getText().strip();if(!raw.isEmpty())for(String part:raw.split(";",-1)){
                    BigDecimal hi=weight(part);if(hi==null||lo!=null&&lo.compareTo(hi)>=0)throw new IllegalArgumentException("Границы веса должны идти строго по возрастанию.");
                    newRules.add(new Parameters(n+" · "+(lo==null?"до "+num(hi):"свыше "+num(lo)+" до "+num(hi))+" кг",sex.getValue(),a,b,rankMin.getValue(),rankMax.getValue(),lo,hi,profileId));lo=hi;
                }
                if(openEnd.isSelected()&&lo!=null)newRules.add(new Parameters(n+" · свыше "+num(lo)+" кг",sex.getValue(),a,b,rankMin.getValue(),rankMax.getValue(),lo,null,profileId));
                if(newRules.isEmpty())throw new IllegalArgumentException("Введите границы веса. Для произвольного диапазона измените отдельное правило.");
            }else newRules.add(new Parameters(n,sex.getValue(),a,b,rankMin.getValue(),rankMax.getValue(),null,null,null));
            if(selected!=null){replaceSelected(newRules.getFirst());return;}
            var next=new ArrayList<>(draft);next.addAll(newRules);validate(next);draft.addAll(newRules);dirty=true;render();message("Добавлено правил: "+newRules.size()+". Сохраните положение.");
        }catch(IllegalArgumentException ex){message(ex.getMessage());}
    }
    private void replaceSelected(Parameters p){try{var next=new ArrayList<>(draft);next.set(next.indexOf(selected),p);validate(next);draft.clear();draft.addAll(next);dirty=true;choose(p);render();message("Правило изменено. Сохраните положение.");}catch(IllegalArgumentException e){message(e.getMessage());}}
    private void validate(List<Parameters> list){for(int i=0;i<list.size();i++){if(list.get(i).name().length()>300)throw new IllegalArgumentException("Слишком длинное название.");for(int j=0;j<i;j++)if(overlap(list.get(i),list.get(j)))throw new IllegalArgumentException("Пересечение: "+list.get(i).name()+" / "+list.get(j).name());}}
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
