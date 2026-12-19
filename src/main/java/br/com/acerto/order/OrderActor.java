package br.com.acerto.order;

/** Who acted on an order after it was placed: cancelled it or confirmed its pickup (ADR-0012). */
public enum OrderActor {
    ADMIN,
    CLIENT
}
