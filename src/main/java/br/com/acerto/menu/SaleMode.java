package br.com.acerto.menu;

/**
 * How an offering is sold: a fixed number of P and G meals, or made to order until a deadline.
 */
public enum SaleMode {

    STOCK("Quantidade fixa"),
    PRE_ORDER("Por encomenda");

    private final String label;

    SaleMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
