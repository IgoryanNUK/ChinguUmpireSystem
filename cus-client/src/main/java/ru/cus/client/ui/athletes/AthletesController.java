package ru.cus.client.ui.athletes;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.ListChangeListener;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.util.Locale;

public final class AthletesController {
    @FXML private TextField searchField;
    @FXML private ComboBox<String> clubFilter;
    @FXML private Label totalCount, clubCount, admittedCount, rowCount;
    @FXML private TableView<AthleteRow> table;
    @FXML private TableColumn<AthleteRow, String> nameColumn, clubColumn, statusColumn;
    @FXML private TableColumn<AthleteRow, Integer> ageColumn;
    @FXML private TableColumn<AthleteRow, Double> weightColumn;
    private final AthletesViewModel model = new AthletesViewModel();

    @FXML private void initialize() {
        searchField.textProperty().bindBidirectional(model.searchProperty());
        clubFilter.setItems(model.clubs());
        clubFilter.setValue(AthletesViewModel.ALL);
        clubFilter.valueProperty().bindBidirectional(model.clubProperty());
        nameColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().name()));
        clubColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().club()));
        ageColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().age()));
        weightColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().weight()));
        statusColumn.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().status()));
        weightColumn.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(Double value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? null : String.format(Locale.ROOT, "%.1f", value));
            }
        });
        statusColumn.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                getStyleClass().removeAll("status-good", "status-warning");
                setText(empty ? null : value);
                if (!empty && value != null) getStyleClass().add(value.equals("Допущен") ? "status-good" : "status-warning");
            }
        });
        model.rows().comparatorProperty().bind(table.comparatorProperty());
        table.setItems(model.rows());
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Нет участников по выбранным фильтрам"));
        totalCount.setText(Integer.toString(model.total()));
        clubCount.setText(Integer.toString(model.clubs().size() - 1));
        admittedCount.setText(Long.toString(model.admitted()));
        model.rows().addListener((ListChangeListener<AthleteRow>) change -> updateCount());
        updateCount();
    }
    private void updateCount() { rowCount.setText("Показано: " + model.rows().size() + " из " + model.total()); }
    @FXML private void resetFilters() { searchField.clear(); clubFilter.setValue(AthletesViewModel.ALL); }
}
