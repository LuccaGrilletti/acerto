package br.com.acerto.account;

public enum EntryType {

    /** Increases what the client owes, for example an order. */
    CHARGE("Cobrança"),
    /** Money received from the client; decreases what they owe. */
    PAYMENT("Pagamento"),
    /** A correction in either direction, always with a reason. */
    ADJUSTMENT("Ajuste"),
    /** Cancels one earlier entry with the opposite amount. */
    REVERSAL("Estorno"),
    /** A courtesy or discount granted by the admin; lowers what the client owes, with a reason. */
    DISCOUNT("Desconto");

    private final String label;

    EntryType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
