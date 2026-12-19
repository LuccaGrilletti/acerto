package br.com.acerto.account;

public enum PaymentMethod {

    CASH("Dinheiro"),
    PIX("PIX"),
    CARD("Cartão"),
    OTHER("Outro");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
