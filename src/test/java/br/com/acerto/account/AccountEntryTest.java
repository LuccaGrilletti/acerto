package br.com.acerto.account;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AccountEntryTest {

    private static final UUID CLIENT = UUID.randomUUID();
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 14, 30);
    private static final LocalDate TODAY = NOW.toLocalDate();

    private static void assertRule(AccountRule expected, Executable action) {
        AccountRuleException e = assertThrows(AccountRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    private static AccountEntry saved(AccountEntry entry) {
        ReflectionTestUtils.setField(entry, "id", UUID.randomUUID());
        return entry;
    }

    @Test
    @DisplayName("A charge is positive, dated today and keeps its description")
    void createsCharge() {
        AccountEntry charge = AccountEntry.charge(CLIENT, new BigDecimal("30"), "  Pedido 1 ", NOW);

        assertEquals(EntryType.CHARGE, charge.getType());
        assertEquals(CLIENT, charge.getClientId());
        assertEquals(new BigDecimal("30.00"), charge.getAmount());
        assertEquals("Pedido 1", charge.getDescription());
        assertEquals(TODAY, charge.getEffectiveDate());
        assertEquals(NOW, charge.getRecordedAt());
        assertNull(charge.getPaymentMethod());
        assertNull(charge.getReversesEntryId());
    }

    @Test
    @DisplayName("A charge needs a positive amount and a description")
    void rejectsInvalidCharge() {
        assertThrows(IllegalArgumentException.class, () -> AccountEntry.charge(CLIENT, BigDecimal.ZERO, "Pedido", NOW));
        assertThrows(IllegalArgumentException.class, () -> AccountEntry.charge(CLIENT, new BigDecimal("-1"), "Pedido", NOW));
        assertThrows(IllegalArgumentException.class, () -> AccountEntry.charge(CLIENT, BigDecimal.TEN, " ", NOW));
    }

    @Test
    @DisplayName("A payment is stored as a negative amount with its method and informed date")
    void createsPayment() {
        LocalDate tuesday = TODAY.minusDays(3);

        AccountEntry payment = AccountEntry.payment(CLIENT, new BigDecimal("50"), PaymentMethod.PIX, tuesday, null, NOW);

        assertEquals(EntryType.PAYMENT, payment.getType());
        assertEquals(new BigDecimal("-50.00"), payment.getAmount());
        assertEquals(PaymentMethod.PIX, payment.getPaymentMethod());
        assertEquals(tuesday, payment.getEffectiveDate());
        assertEquals(NOW, payment.getRecordedAt());
        assertNull(payment.getDescription());
    }

    @Test
    @DisplayName("A payment may be dated today but not in the future")
    void rejectsFuturePayment() {
        AccountEntry today = AccountEntry.payment(CLIENT, BigDecimal.TEN, PaymentMethod.CASH, TODAY, null, NOW);
        assertEquals(TODAY, today.getEffectiveDate());

        assertRule(AccountRule.PAYMENT_DATE_IN_FUTURE,
                () -> AccountEntry.payment(CLIENT, BigDecimal.TEN, PaymentMethod.CASH, TODAY.plusDays(1), null, NOW));
    }

    @Test
    @DisplayName("A payment needs a positive amount, a method and a date")
    void rejectsInvalidPayment() {
        assertThrows(IllegalArgumentException.class,
                () -> AccountEntry.payment(CLIENT, new BigDecimal("-5"), PaymentMethod.CASH, TODAY, null, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> AccountEntry.payment(CLIENT, BigDecimal.TEN, null, TODAY, null, NOW));
        assertThrows(IllegalArgumentException.class,
                () -> AccountEntry.payment(CLIENT, BigDecimal.TEN, PaymentMethod.CASH, null, null, NOW));
    }

    @Test
    @DisplayName("An adjustment keeps its sign and requires a reason")
    void createsAdjustment() {
        AccountEntry discount = AccountEntry.adjustment(CLIENT, new BigDecimal("-5"), "Desconto", NOW);
        AccountEntry extra = AccountEntry.adjustment(CLIENT, new BigDecimal("3.5"), "Embalagem", NOW);

        assertEquals(new BigDecimal("-5.00"), discount.getAmount());
        assertEquals(new BigDecimal("3.50"), extra.getAmount());
        assertEquals("Desconto", discount.getDescription());
        assertEquals(TODAY, discount.getEffectiveDate());
        assertThrows(IllegalArgumentException.class,
                () -> AccountEntry.adjustment(CLIENT, BigDecimal.ZERO, "Nada", NOW));
        assertRule(AccountRule.REASON_REQUIRED, () -> AccountEntry.adjustment(CLIENT, BigDecimal.ONE, "  ", NOW));
    }

    @Test
    @DisplayName("A reversal cancels a charge with the opposite amount and points to it")
    void createsReversal() {
        AccountEntry charge = saved(AccountEntry.charge(CLIENT, new BigDecimal("50"), "Pedido", NOW.minusDays(1)));

        AccountEntry reversal = AccountEntry.reversalOf(charge, "Pedido cancelado: viajou", NOW);

        assertEquals(EntryType.REVERSAL, reversal.getType());
        assertTrue(reversal.isReversal());
        assertEquals(CLIENT, reversal.getClientId());
        assertEquals(new BigDecimal("-50.00"), reversal.getAmount());
        assertEquals(charge.getId(), reversal.getReversesEntryId());
        assertEquals(TODAY, reversal.getEffectiveDate());
        assertNull(reversal.getPaymentMethod());
        assertEquals(0, charge.getAmount().add(reversal.getAmount()).signum());
    }

    @Test
    @DisplayName("A discount can be reversed, when its order is cancelled")
    void reversesDiscount() {
        AccountEntry discount = saved(AccountEntry.discount(CLIENT, new BigDecimal("5"), "Cortesia", NOW));

        assertEquals(new BigDecimal("5.00"), AccountEntry.reversalOf(discount, "Pedido cancelado", NOW).getAmount());
    }

    @Test
    @DisplayName("Payments and adjustments are never reversed: money stays as credit (ADR-0011)")
    void neverReversesPaymentsOrAdjustments() {
        AccountEntry payment = saved(AccountEntry.payment(CLIENT, new BigDecimal("50"), PaymentMethod.PIX,
                TODAY, null, NOW));
        AccountEntry adjustment = saved(AccountEntry.adjustment(CLIENT, new BigDecimal("-10"), "Erro de digitação", NOW));

        assertRule(AccountRule.ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE, () -> AccountEntry.reversalOf(payment, "Erro", NOW));
        assertRule(AccountRule.ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE, () -> AccountEntry.reversalOf(adjustment, "Erro", NOW));
    }

    @Test
    @DisplayName("A reversal requires a reason, a saved original, and cannot reverse another reversal")
    void rejectsInvalidReversal() {
        AccountEntry charge = AccountEntry.charge(CLIENT, BigDecimal.TEN, "Pedido", NOW);
        assertThrows(IllegalArgumentException.class, () -> AccountEntry.reversalOf(charge, "Erro", NOW));

        AccountEntry savedCharge = saved(charge);
        assertRule(AccountRule.REASON_REQUIRED, () -> AccountEntry.reversalOf(savedCharge, null, NOW));

        AccountEntry reversal = saved(AccountEntry.reversalOf(savedCharge, "Erro", NOW));
        assertRule(AccountRule.ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE, () -> AccountEntry.reversalOf(reversal, "Erro", NOW));
    }

    @Test
    @DisplayName("Every entry needs a client and a recording time")
    void requiresClientAndTime() {
        assertThrows(IllegalArgumentException.class, () -> AccountEntry.charge(null, BigDecimal.TEN, "Pedido", NOW));
        assertThrows(IllegalArgumentException.class, () -> AccountEntry.charge(CLIENT, BigDecimal.TEN, "Pedido", null));
    }

    @Test
    @DisplayName("Rejects a description longer than the column allows")
    void rejectsLongDescription() {
        String text = "a".repeat(AccountEntry.DESCRIPTION_MAX_LENGTH + 1);

        assertThrows(IllegalArgumentException.class, () -> AccountEntry.charge(CLIENT, BigDecimal.TEN, text, NOW));
    }

    @Test
    @DisplayName("A discount is stored as a negative amount and requires a reason")
    void createsDiscount() {
        AccountEntry discount = AccountEntry.discount(CLIENT, new BigDecimal("50"), "Cortesia: ajudou na entrega", NOW);

        assertEquals(EntryType.DISCOUNT, discount.getType());
        assertEquals(new BigDecimal("-50.00"), discount.getAmount());
        assertEquals("Cortesia: ajudou na entrega", discount.getDescription());
        assertEquals(TODAY, discount.getEffectiveDate());
        assertThrows(IllegalArgumentException.class,
                () -> AccountEntry.discount(CLIENT, new BigDecimal("-5"), "Erro", NOW));
        assertRule(AccountRule.REASON_REQUIRED, () -> AccountEntry.discount(CLIENT, BigDecimal.TEN, " ", NOW));
    }
}
