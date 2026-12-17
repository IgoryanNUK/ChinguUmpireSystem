package ru.cus.client.api;

import java.time.Instant;
import java.util.*;

public final class AdministrationModels {
    private AdministrationModels() {}
    public enum ResultDetail { BASIC, DETAILED, DEBUG }
    public record DisciplineOption(UUID id,String code,String name,boolean enabled) {}
    public record Configuration(Boolean thirdPlaceMatch,ResultDetail resultDetail,List<DisciplineOption> disciplines,boolean ageReferenceEditable) {
        public Configuration { disciplines=List.copyOf(disciplines); }
    }
    public record ConfigurationInput(Boolean thirdPlaceMatch,ResultDetail resultDetail,Map<UUID,Boolean> enabledDisciplines) {
        public ConfigurationInput {
            Objects.requireNonNull(resultDetail); enabledDisciplines=Map.copyOf(enabledDisciplines);
            if(!enabledDisciplines.containsValue(true)) throw new IllegalArgumentException("Выберите хотя бы одну дисциплину.");
        }
    }
    public record Mat(UUID id,int number,String name,boolean enabled,boolean controllerConnected) {}
    public record MatInput(String name,boolean enabled) {
        public MatInput {
            name=name==null?"":name.strip();
            if(name.isBlank()||name.length()>120) throw new IllegalArgumentException("Укажите название доянга (до 120 символов).");
        }
    }
    public record Grant(UUID id,AuthClient.Role role,UUID matId,String label,Instant createdAt,Instant expiresAt,Instant revokedAt) {
        public boolean valid() {return revokedAt==null && Instant.now().isBefore(expiresAt);}
    }
    public record GrantInput(AuthClient.Role role,UUID matId,String label,int validHours) {
        public GrantInput {
            if(role==null||role==AuthClient.Role.SECRETARY||(role==AuthClient.Role.ARBITER)!=(matId!=null)) throw new IllegalArgumentException("Выберите роль и доянг.");
            label=label==null?"":label.strip();
            if(label.isBlank()||label.length()>120||validHours<1||validHours>168) throw new IllegalArgumentException("Укажите название и срок от 1 до 168 часов.");
        }
    }
    public record CreatedGrant(Grant grant,String code) {
        public CreatedGrant {
            Objects.requireNonNull(grant);
            if(code==null||!code.matches("[0-9]{6}")) throw new IllegalArgumentException("Некорректный ответ сервера.");
        }
        @Override public String toString(){return "CreatedGrant["+grant.id()+"]";}
    }
    public record AccessSnapshot(List<Mat> mats,List<Grant> grants) {
        public AccessSnapshot { mats=List.copyOf(mats); grants=List.copyOf(grants); }
        public String matName(UUID id){return mats.stream().filter(m->m.id().equals(id)).map(Mat::name).findFirst().orElse("—");}
    }
}
