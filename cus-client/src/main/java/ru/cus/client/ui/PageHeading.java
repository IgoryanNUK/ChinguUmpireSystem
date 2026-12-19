package ru.cus.client.ui;

import javafx.geometry.Pos;
import javafx.scene.layout.HBox;

/** Shared baseline for the secretary workspace, including pages with taller controls. */
public final class PageHeading {
    private PageHeading(){}
    public static HBox align(HBox row){
        row.setAlignment(Pos.CENTER_LEFT);
        row.setSpacing(10);
        row.setMinHeight(48);
        row.setPrefHeight(48);
        row.setMaxHeight(48);
        return row;
    }
}
