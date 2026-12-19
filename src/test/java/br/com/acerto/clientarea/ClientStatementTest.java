package br.com.acerto.clientarea;

import br.com.acerto.account.AccountEntry;
import br.com.acerto.account.AccountStatement;
import br.com.acerto.account.PaymentMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientStatementTest {

    private static final UUID CLIENT = UUID.randomUUID();
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 19, 10, 0);

    private static AccountEntry saved(AccountEntry entry) {
        ReflectionTestUtils.setField(entry, "id", UUID.randomUUID());
        return entry;
    }

    private static ClientStatement.Line lineFor(ClientStatement statement, int index) {
        return statement.lines().get(index);
    }

    @Test
    @DisplayName("Labels each entry for the customer and never shows a reason the admin wrote")
    void hidesInternalReasons() {
        AccountEntry charge = saved(AccountEntry.charge(CLIENT, new BigDecimal("50"), "Pedido para 21/12", NOW));
        AccountEntry payment = saved(AccountEntry.payment(CLIENT, new BigDecimal("30"), PaymentMethod.PIX,
                NOW.toLocalDate(), "Pagou pelo celular da mãe", NOW));
        AccountEntry discount = saved(AccountEntry.discount(CLIENT, new BigDecimal("5"), "Ajudou na entrega", NOW));
        AccountEntry adjustment = saved(AccountEntry.adjustment(CLIENT, new BigDecimal("2"), "Esqueci a taxa", NOW));

        ClientStatement statement = ClientStatement.of(new AccountStatement(new BigDecimal("17.00"),
                List.of(adjustment, discount, payment, charge)));

        List<String> labels = statement.lines().stream().map(ClientStatement.Line::label).toList();
        assertEquals(List.of("Ajuste", "Desconto", "Pagamento (PIX)", "Pedido para 21/12"), labels);
        assertEquals(new BigDecimal("-5.00"), lineFor(statement, 1).amount());
        assertEquals(new BigDecimal("17.00"), statement.balance());
        assertTrue(statement.owes());
    }

    @Test
    @DisplayName("A cancelled order shows as cancelled, without the cancellation reason")
    void showsCancelledOrder() {
        AccountEntry charge = saved(AccountEntry.charge(CLIENT, new BigDecimal("50"), "Pedido para 21/12", NOW));
        AccountEntry discount = saved(AccountEntry.discount(CLIENT, new BigDecimal("5"), "Cortesia", NOW));
        AccountEntry chargeReversal = saved(AccountEntry.reversalOf(charge, "Pedido cancelado: brigou com a gente", NOW));
        AccountEntry discountReversal = saved(AccountEntry.reversalOf(discount, "Pedido cancelado: brigou", NOW));

        ClientStatement statement = ClientStatement.of(new AccountStatement(BigDecimal.ZERO.setScale(2),
                List.of(discountReversal, chargeReversal, discount, charge)));

        assertEquals("Desconto cancelado", lineFor(statement, 0).label());
        assertEquals("Pedido cancelado", lineFor(statement, 1).label());
        assertTrue(lineFor(statement, 2).cancelled());
        assertTrue(lineFor(statement, 3).cancelled());
        assertFalse(lineFor(statement, 0).cancelled());
        assertTrue(statement.lines().stream().noneMatch(line -> line.label().contains("brigou")));
    }
}
