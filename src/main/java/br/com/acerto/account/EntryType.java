package br.com.acerto.account;

public enum EntryType {

    /** Increases what the client owes, for example an order. */
    CHARGE("Cobrança"),
    /** Money received from the client; decreases what they owe. */
    PAYMENT("Pagamento"),
    /** A correction in either direction, always with a reason. */
    ADJUSTMENT("Ajuste"),
    /**
     * Cancels one earlier charge or discount with the opposite amount, when its order is cancelled
     * (ADR-0011). Payments are never reversed: money stays as credit. Older rows may reverse other
     * types, from before that decision.
     */
    REVERSAL("Cancelamento"),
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
