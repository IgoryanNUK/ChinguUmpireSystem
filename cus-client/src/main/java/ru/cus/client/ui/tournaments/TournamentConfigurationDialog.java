package ru.cus.client.ui.tournaments;

import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import ru.cus.client.api.AdministrationModels.*;
import java.util.*;

final class TournamentConfigurationDialog {
    private TournamentConfigurationDialog() {}
    static ConfigurationInput show(Node owner,boolean dark,Configuration config) {
        Dialog<ConfigurationInput> dialog=new Dialog<>();StyledDialogs.style(dialog,owner,dark);
        dialog.getDialogPane().setPrefWidth(490);
        Map<UUID,CheckBox> disciplines=new LinkedHashMap<>();
        VBox options=new VBox(9);
        for(DisciplineOption d:config.disciplines()){
            CheckBox cb=new CheckBox(d.name());cb.setSelected(d.enabled());disciplines.put(d.id(),cb);options.getChildren().add(cb);
        }
        ComboBox<String> third=new ComboBox<>();third.setMaxWidth(Double.MAX_VALUE);
        if(config.thirdPlaceMatch()==null)third.getItems().add("Не настроено");
        third.getItems().addAll("Два третьих места","Бой за третье место");
        third.setValue(config.thirdPlaceMatch()==null?"Не настроено":config.thirdPlaceMatch()?"Бой за третье место":"Два третьих места");
        ComboBox<ResultDetail> detail=new ComboBox<>();detail.getItems().setAll(ResultDetail.values());detail.setMaxWidth(Double.MAX_VALUE);
        detail.setConverter(new javafx.util.StringConverter<>() {
            public String toString(ResultDetail value){return value==null?"":switch(value){
                case BASIC -> "Базовая";case DETAILED -> "Подробная";case DEBUG -> "Диагностическая";
            };}
            public ResultDetail fromString(String value){return null;}
        });detail.setValue(config.resultDetail());
        Label thirdLabel=new Label("Третье место");thirdLabel.setLabelFor(third);
        Label detailLabel=new Label("Детализация результатов");detailLabel.setLabelFor(detail);
        Label note=new Label("Изменения применяются к новым жеребьёвкам и результатам.");note.setWrapText(true);note.getStyleClass().add("muted");
        Label error=new Label();error.setWrapText(true);error.getStyleClass().add("startup-error");error.setManaged(false);error.setVisible(false);
        dialog.getDialogPane().setContent(StyledDialogs.content("Настройки соревнований",
                new VBox(8,new Label("Дисциплины"),options),new Separator(),
                new VBox(6,thirdLabel,third),new VBox(6,detailLabel,detail),note,error));
        ButtonType save=new ButtonType("Сохранить",ButtonBar.ButtonData.OK_DONE),cancel=new ButtonType("Отмена",ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(cancel,save);
        ConfigurationInput[] result={null};
        Button submit=(Button)dialog.getDialogPane().lookupButton(save);submit.getStyleClass().add("primary-button");
        submit.addEventFilter(javafx.event.ActionEvent.ACTION,e->{
            try{
                Map<UUID,Boolean> enabled=new LinkedHashMap<>();disciplines.forEach((id,cb)->enabled.put(id,cb.isSelected()));
                Boolean fight=switch(third.getValue()){case "Не настроено" -> null;case "Бой за третье место" -> true;default -> false;};
                result[0]=new ConfigurationInput(fight,detail.getValue(),enabled);
            }catch(IllegalArgumentException ex){error.setText(ex.getMessage());error.setManaged(true);error.setVisible(true);e.consume();}
        });
        dialog.setResultConverter(b->b==save?result[0]:null);
        return dialog.showAndWait().orElse(null);
    }
}
