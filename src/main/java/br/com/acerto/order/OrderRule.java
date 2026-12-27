package br.com.acerto.order;

/**
 * Business rules of orders, each with the message shown to the admin or the customer when broken.
 */
public enum OrderRule {

    CLIENT_INACTIVE("Este cliente está desativado"),
    EMPTY_ORDER("Adicione pelo menos um item ao pedido"),
    OFFERING_NOT_FOUND("Um dos pratos escolhidos não está mais no cardápio"),
    MENU_NOT_PUBLISHED("Só é possível pedir de um cardápio publicado"),
    OFFERING_NOT_ON_DATE("Todos os itens precisam ser do dia do pedido"),
    INVALID_QUANTITY("A quantidade de cada item precisa estar entre 1 e " + OrderItem.MAX_QUANTITY),
    OPTION_NOT_ALLOWED("Este prato não permite uma das opções escolhidas"),
    ACCOMPANIMENT_CHANGED("Os acompanhamentos deste prato mudaram; confira o pedido"),
    CONFLICTING_OPTIONS("\"Só prato principal\" já vem sem feijão; escolha só uma das opções"),
    OUT_OF_STOCK("Não há marmitas suficientes"),
    ALREADY_CANCELLED("Este pedido já foi cancelado"),
    CANCELLATION_REASON_REQUIRED("Informe o motivo do cancelamento"),
    ORDER_CANCELLED("Este pedido está cancelado"),
    DISCOUNT_EXCEEDS_ORDER("O desconto não pode ser maior do que o valor do pedido ainda sem desconto"),
    CANCELLATION_REASON_TOO_LONG("Motivo muito longo (até " + OrderCancellation.REASON_MAX_LENGTH + " caracteres)"),
    ALREADY_PICKED_UP("Este pedido já foi retirado"),
    PICKUP_BEFORE_DELIVERY_DAY("A retirada só pode ser confirmada a partir do dia do pedido"),
    CUSTOMER_DEADLINE_PASSED("O prazo para cancelar este pedido acabou; fale com a gente"),
    ORDERING_CLOSED("Os pedidos para este prato já fecharam"),
    DEBT_LIMIT_EXCEEDED("Com este pedido, sua conta passaria do limite; acerte o que está em aberto para continuar pedindo"),
    PRICE_CHANGED("Os preços mudaram desde que você revisou o pedido; confira o novo total");

    private final String message;

    OrderRule(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
