package br.com.acerto.menu;

import java.time.LocalDate;

public class DuplicateWeeklyMenuException extends RuntimeException {
    public DuplicateWeeklyMenuException(LocalDate weekStart) {
        super("A menu for the week starting on " + weekStart + " already exists");
    }
}
