package ru.cus.client.ui.athletes;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import java.util.Locale;
import java.util.Objects;

public final class AthletesViewModel {
    public static final String ALL = "Все клубы";
    private final ObservableList<AthleteRow> source = FXCollections.observableArrayList(
            new AthleteRow("Иванов Артём", "Чингу", 15, 52.0, "Допущен"),
            new AthleteRow("Петров Максим", "Спарта", 16, 58.4, "Допущен"),
            new AthleteRow("Смирнова Анна", "Чингу", 14, 45.2, "Допущен"),
            new AthleteRow("Волков Дмитрий", "Тайфун", 17, 63.1, "На проверке"),
            new AthleteRow("Соколов Никита", "Чингу", 15, 55.8, "Допущен"),
            new AthleteRow("Кузнецов Илья", "Спарта", 16, 62.5, "Допущен"),
            new AthleteRow("Орлова Елена", "Тайфун", 14, 48.0, "На проверке"),
            new AthleteRow("Морозова Мария", "Спарта", 15, 50.2, "Допущен"),
            new AthleteRow("Лебедев Павел", "Чингу", 17, 65.0, "Допущен"),
            new AthleteRow("Фёдоров Иван", "Тайфун", 14, 47.8, "На проверке"));
    private final FilteredList<AthleteRow> filtered = new FilteredList<>(source);
    private final SortedList<AthleteRow> sorted = new SortedList<>(filtered);
    private final StringProperty search = new SimpleStringProperty("");
    private final StringProperty club = new SimpleStringProperty(ALL);

    public AthletesViewModel() {
        search.addListener((o, a, b) -> refresh());
        club.addListener((o, a, b) -> refresh());
    }
    private void refresh() {
        String query = Objects.toString(search.get(), "").strip().toLowerCase(Locale.ROOT);
        filtered.setPredicate(row -> (row.name() + " " + row.club()).toLowerCase(Locale.ROOT).contains(query)
                && (club.get() == null || ALL.equals(club.get()) || row.club().equals(club.get())));
    }
    public StringProperty searchProperty() { return search; }
    public StringProperty clubProperty() { return club; }
    public SortedList<AthleteRow> rows() { return sorted; }
    public int total() { return source.size(); }
    public long admitted() { return source.stream().filter(r -> r.status().equals("Допущен")).count(); }
    public ObservableList<String> clubs() {
        ObservableList<String> values = FXCollections.observableArrayList(ALL);
        values.addAll(source.stream().map(AthleteRow::club).distinct().sorted().toList());
        return values;
    }
}
