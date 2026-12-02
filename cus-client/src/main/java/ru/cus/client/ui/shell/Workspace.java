package ru.cus.client.ui.shell;

import java.util.List;

// UI workspace, not a security role. Authorization will be enforced by the server.
public enum Workspace {
    SECRETARY("Секретарь", List.of(Page.OVERVIEW, Page.ATHLETES, Page.CLUBS,
            Page.CATEGORIES, Page.DRAW, Page.BRACKETS, Page.TATAMI, Page.REPORTS)),
    CHIEF("Главный судья", List.of(Page.OVERVIEW, Page.BRACKETS, Page.TATAMI, Page.REPORTS)),
    REFEREE("Президент жюри", List.of(Page.OVERVIEW, Page.MATCHES, Page.SCOREBOARD, Page.HARDWARE));

    private final String label;
    private final List<Page> pages;
    Workspace(String label, List<Page> pages) { this.label = label; this.pages = pages; }
    public List<Page> pages() { return pages; }
    @Override public String toString() { return label; }
}
