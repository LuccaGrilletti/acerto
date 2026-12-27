package br.com.acerto.menu;

/**
 * Business rules of the weekly menu. Each carries the message shown to the admin when broken,
 * so the screens can explain a rejection without duplicating the rule.
 */
public enum MenuRule {

    WEEK_START_NOT_MONDAY("O cardápio precisa começar numa segunda-feira"),
    DATE_OUTSIDE_WEEK("A data precisa estar dentro da semana do cardápio"),
    DISH_INACTIVE("Este prato está desativado"),
    DISH_ALREADY_ON_DAY("Este prato já está no cardápio deste dia"),
    INVALID_STOCK_QUANTITIES("Informe as quantidades P e G (zero ou mais), com pelo menos uma marmita"),
    DEADLINE_AFTER_DAY("O fechamento das encomendas precisa ser até o dia da oferta"),
    MENU_NOT_DRAFT("Este cardápio já foi publicado"),
    MENU_NOT_PUBLISHED("Só dá para encerrar as vendas de um cardápio publicado"),
    OFFERING_HAS_ORDERS("Este prato já teve pedidos e não pode ser removido; encerre as vendas dele"),
    QUANTITY_BELOW_ORDERED("A quantidade não pode ser menor do que o que já foi pedido"),
    EMPTY_MENU("Adicione pelo menos um prato antes de publicar"),
    OFFERING_NOT_FOUND("Este prato não está no cardápio"),
    CLEARANCE_DAY_NOT_EMPTY("O saldão precisa ser num dia sem pratos no cardápio"),
    CLEARANCE_EMPTY("Não há sobras para o saldão; informe pelo menos uma marmita"),
    CLEARANCE_INVALID_QUANTITY("As quantidades de sobra não podem ser negativas"),
    NOT_STOCK_OFFERING("Isso só vale para pratos de quantidade fixa");

    private final String message;

    MenuRule(String message) {
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
