package ru.cus.client.ui.athletes;

// UI-only demonstration model; not a persistence entity or API contract.
public record AthleteRow(String name, String club, int age, double weight, String status) { }
