package ru.cus.client.ui.registry;

import com.fasterxml.jackson.databind.JsonNode;
import ru.cus.client.api.CategoryClient;
import ru.cus.client.ui.referee.ScoreboardWindow.Prepared;
import java.util.*;
import static ru.cus.client.ui.registry.RegistryUi.*;

/** Public announcements require an explicit star on this mat. Queue order
 * alone never announces a pair; the current/invalid bout is never announced. */
final class PreparationPlanner {
    private PreparationPlanner(){}
    static List<Prepared> select(JsonNode data,UUID active){
        if(data==null)return List.of();
        return select(CategoryClient.nodes(data.path("fights")),CategoryForms.uuid(data,"nextMatchId"),active);
    }
    static List<Prepared> select(List<JsonNode> ordered,UUID marked,UUID active){
        if(marked==null||marked.equals(active))return List.of();
        for(var f:ordered){
            var m=f.path("match");
            if(!marked.equals(id(m))||!"READY".equals(t(m,"status")))continue;
            String red=personId(f,"red"),blue=personId(f,"blue");
            if(red.isBlank()||blue.isBlank()||red.equals(blue))return List.of();
            return List.of(new Prepared(t(f.path("bracket"),"categoryName"),fio(f.path("red")),fio(f.path("blue")),t(f.path("red"),"clubName"),t(f.path("blue"),"clubName")));
        }
        return List.of();
    }
    private static String personId(JsonNode f,String side){
        String id=t(f.path(side),"id");return id.isBlank()?t(f.path("match"),side+"EntryId"):id;
    }
}
