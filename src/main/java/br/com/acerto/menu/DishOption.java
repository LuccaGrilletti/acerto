package br.com.acerto.menu;

/**
 * Optional modifiers a dish may allow. Size (P/G) is not here because every dish has it.
 */
public enum DishOption {

    WITHOUT_BEANS("Sem feijão"),
    PROTEIN_ONLY("Só prato principal");

    private final String label;

    DishOption(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
