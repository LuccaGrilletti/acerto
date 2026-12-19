package br.com.acerto.menu;

/** The two sizes every dish is sold in. */
public enum MealSize {

    SMALL("P"),
    LARGE("G");

    private final String label;

    MealSize(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
