package br.com.acerto.order;

/** Who acted on an order: placed it (ADR-0013), cancelled it or confirmed its pickup (ADR-0012). */
public enum OrderActor {
    ADMIN,
    CLIENT
}
