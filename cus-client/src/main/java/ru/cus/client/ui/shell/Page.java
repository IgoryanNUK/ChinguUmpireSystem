package ru.cus.client.ui.shell;

public enum Page {
    OVERVIEW("Обзор", "Состояние соревнований", "M3 3H10V10H3Z M14 3H21V10H14Z M3 14H10V21H3Z M14 14H21V21H14Z"),
    ATHLETES("Спортсмены", "Список участников соревнований", "M16 21V19A4 4 0 0 0 12 15H6A4 4 0 0 0 2 19V21 M9 11A4 4 0 1 0 9 3A4 4 0 1 0 9 11 M22 21V19A4 4 0 0 0 18 15 M16 3A4 4 0 0 1 16 11"),
    CLUBS("Клубы", "Справочник спортивных клубов", "M3 21V5H15V21 M15 10H21V21 M1 21H23 M7 9H11 M7 13H11 M7 17H11"),
    CATEGORIES("Категории", "Возрастные и весовые категории", "M12 2L22 7L12 12L2 7Z M2 12L12 17L22 12 M2 17L12 22L22 17"),
    DRAW("Жеребьёвка", "Распределение участников по сеткам", "M3 5H5C10 5 14 19 19 19H22 M18 15L22 19L18 23 M3 19H5C7 19 8 17 10 14 M14 10C16 7 17 5 19 5H22 M18 1L22 5L18 9"),
    BRACKETS("Пульки", "Турнирные сетки и результаты", "M3 3H8V8H3Z M3 16H8V21H3Z M8 5H12V18H8 M12 12H16 M16 9H21V15H16Z"),
    TATAMI("Ковры", "Распределение пулек между коврами", "M3 4H21V20H3Z M12 4V20 M6 8H9V16H6Z M15 8H18V16H15Z"),
    REPORTS("Протоколы", "Итоговые документы соревнований", "M5 2H14L19 7V22H5Z M14 2V7H19 M8 12H16 M8 16H16"),
    MATCHES("Поединки", "Очередь и проведение поединков", "M3 5H21 M3 12H21 M3 19H21 M7 3V7 M12 10V14 M17 17V21"),
    SCOREBOARD("Табло", "Управление зрительским экраном", "M3 3H21V17H3Z M8 21H16 M12 17V21"),
    HARDWARE("Оборудование", "Контроллер ESP32 и судейские пульты", "M6 6H18V18H6Z M9 9H15V15H9Z M9 2V6 M15 2V6 M9 18V22 M15 18V22 M2 9H6 M2 15H6 M18 9H22 M18 15H22"),
    SETTINGS("Настройки", "Настройки рабочего места", "M12 8A4 4 0 1 0 12 16A4 4 0 1 0 12 8 M12 2V5 M12 19V22 M2 12H5 M19 12H22 M5 5L7 7 M17 17L19 19 M5 19L7 17 M17 7L19 5");

    private final String title;
    private final String description;
    private final String icon;
    Page(String title, String description, String icon) {
        this.title = title; this.description = description; this.icon = icon;
    }
    public String title() { return title; }
    public String description() { return description; }
    public String icon() { return icon; }
}
