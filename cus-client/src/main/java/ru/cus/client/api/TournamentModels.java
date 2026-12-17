package ru.cus.client.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class TournamentModels {
    private TournamentModels() {}
    public record Tournament(UUID id, String name, LocalDate startDate, LocalDate endDate,
                             LocalDate ageReferenceDate, String location, String description,
                             String status, String databaseState) {
        public boolean canOpen() { return "READY".equals(databaseState) && !"ARCHIVED".equals(status); }
    }
    public record Discipline(String name, boolean enabled) {}
    public record Snapshot(List<Tournament> tournaments, UUID activeId, List<Discipline> disciplines) {
        public Snapshot { tournaments=List.copyOf(tournaments); disciplines=List.copyOf(disciplines); }
        public Tournament active() { return tournaments.stream().filter(t -> Objects.equals(t.id(),activeId)).findFirst().orElse(null); }
    }
    public record Draft(String name, LocalDate startDate, LocalDate endDate, LocalDate ageReferenceDate,
                        String location, String description, UUID copyFromId) {
        public Draft {
            name=name==null?"":name.strip();
            if(name.isBlank() || name.length()>300) throw new IllegalArgumentException("Укажите название (до 300 символов).");
            if(startDate==null) throw new IllegalArgumentException("Укажите дату начала.");
            if(endDate==null) endDate=startDate;
            if(ageReferenceDate==null) ageReferenceDate=startDate;
            if(endDate.isBefore(startDate)) throw new IllegalArgumentException("Дата окончания раньше даты начала.");
            location=location==null?"":location.strip(); description=description==null?"":description.strip();
            if(location.length()>500 || description.length()>10000) throw new IllegalArgumentException("Слишком длинное место проведения или описание.");
        }
    }
}
