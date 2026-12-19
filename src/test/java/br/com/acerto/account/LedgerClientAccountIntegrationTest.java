package br.com.acerto.account;

import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the ledger against a real PostgreSQL: balances are SQL sums, and immutability, the
 * single-reversal rule and the entry shapes are enforced by the schema.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class LedgerClientAccountIntegrationTest {

    @Autowired
    private ClientAccount account;

    @Autowired
    private ClientService clientService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Clock clock;

    private UUID jane;
    private UUID john;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE clients CASCADE");
        jane = clientService.register("Jane Doe", "11999990000").getId();
        john = clientService.register("John Doe", "11888880000").getId();
        today = LocalDate.now(clock);
    }

    private static void assertRule(AccountRule expected, Executable action) {
        AccountRuleException e = assertThrows(AccountRuleException.class, action);
        assertEquals(expected, e.getRule());
    }

    @Test
    @DisplayName("A client without entries has a zero balance")
    void startsAtZero() {
        assertEquals(new BigDecimal("0.00"), account.balance(jane));
        assertTrue(account.statement(jane).entries().isEmpty());
    }

    @Test
    @DisplayName("Charges increase and payments decrease the balance")
    void chargesAndPayments() {
        account.charge(jane, new BigDecimal("30.00"), "Pedido 1");
        account.charge(jane, new BigDecimal("25.00"), "Pedido 2");
        account.receivePayment(jane, new BigDecimal("40.00"), PaymentMethod.PIX, today, null);

        assertEquals(new BigDecimal("15.00"), account.balance(jane));
    }

    @Test
    @DisplayName("Paying more than owed leaves a credit (negative balance)")
    void overpaymentBecomesCredit() {
        account.charge(jane, new BigDecimal("30.00"), "Pedido 1");
        account.receivePayment(jane, new BigDecimal("50.00"), PaymentMethod.CASH, today, "Adiantado");

        AccountStatement statement = account.statement(jane);
        assertEquals(new BigDecimal("-20.00"), statement.balance());
        assertTrue(statement.hasCredit());
        assertFalse(statement.owes());
    }

    @Test
    @DisplayName("Adjustments move the balance in either direction")
    void adjustments() {
        account.charge(jane, new BigDecimal("30.00"), "Pedido 1");
        account.adjust(jane, new BigDecimal("-5.00"), "Desconto");
        account.adjust(jane, new BigDecimal("2.50"), "Embalagem");

        assertEquals(new BigDecimal("27.50"), account.balance(jane));
    }

    @Test
    @DisplayName("The statement lists entries by effective date, most recent first, with the payment date informed")
    void statementOrder() {
        account.charge(jane, new BigDecimal("30.00"), "Pedido de hoje");
        account.receivePayment(jane, new BigDecimal("10.00"), PaymentMethod.PIX, today.minusDays(3), null);
        account.adjust(jane, new BigDecimal("-1.00"), "Arredondamento");

        List<AccountEntry> entries = account.statement(jane).entries();

        assertEquals(List.of(EntryType.ADJUSTMENT, EntryType.CHARGE, EntryType.PAYMENT),
                entries.stream().map(AccountEntry::getType).toList());
        assertEquals(today.minusDays(3), entries.get(2).getEffectiveDate());
        assertEquals(PaymentMethod.PIX, entries.get(2).getPaymentMethod());
    }

    @Test
    @DisplayName("Rejects a payment dated in the future of the business clock")
    void rejectsFuturePayment() {
        assertRule(AccountRule.PAYMENT_DATE_IN_FUTURE,
                () -> account.receivePayment(jane, BigDecimal.TEN, PaymentMethod.CASH, today.plusDays(1), null));
    }

    @Test
    @DisplayName("Reversing a charge restores the balance and marks it as reversed; the payment stays as credit")
    void reversesCharge() {
        AccountEntry charge = account.charge(jane, new BigDecimal("30.00"), "Pedido 1");
        account.receivePayment(jane, new BigDecimal("30.00"), PaymentMethod.PIX, today, null);

        AccountEntry reversal = account.reverse(jane, charge.getId(), "Pedido cancelado: viajou");

        AccountStatement statement = account.statement(jane);
        assertEquals(new BigDecimal("-30.00"), statement.balance());
        assertEquals(charge.getId(), reversal.getReversesEntryId());
        AccountEntry storedCharge = statement.entries().stream()
                .filter(e -> e.getId().equals(charge.getId())).findFirst().orElseThrow();
        assertTrue(statement.isReversed(storedCharge));
    }

    @Test
    @DisplayName("Rejects reversing an entry twice, a reversal, a payment or an adjustment")
    void rejectsInvalidReversals() {
        AccountEntry charge = account.charge(jane, new BigDecimal("30.00"), "Pedido 1");
        AccountEntry reversal = account.reverse(jane, charge.getId(), "Pedido cancelado");
        AccountEntry payment = account.receivePayment(jane, new BigDecimal("10.00"), PaymentMethod.PIX, today, null);
        AccountEntry adjustment = account.adjust(jane, new BigDecimal("5.00"), "Faltou cobrar a entrega");

        assertRule(AccountRule.ALREADY_REVERSED, () -> account.reverse(jane, charge.getId(), "De novo"));
        assertRule(AccountRule.ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE,
                () -> account.reverse(jane, reversal.getId(), "Desfazer"));
        assertRule(AccountRule.ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE,
                () -> account.reverse(jane, payment.getId(), "Devolver"));
        assertRule(AccountRule.ONLY_CHARGES_AND_DISCOUNTS_REVERSIBLE,
                () -> account.reverse(jane, adjustment.getId(), "Errado"));
        assertEquals(new BigDecimal("-5.00"), account.balance(jane));
    }

    @Test
    @DisplayName("Lists the balance of each client with entries")
    void balancesPerClient() {
        account.charge(jane, new BigDecimal("30.00"), "Pedido");
        account.receivePayment(john, new BigDecimal("10.00"), PaymentMethod.CASH, today, null);
        UUID ana = clientService.register("Ana", "11777770000").getId();

        Map<UUID, BigDecimal> balances = account.balances();

        assertEquals(new BigDecimal("30.00"), balances.get(jane));
        assertEquals(new BigDecimal("-10.00"), balances.get(john));
        assertFalse(balances.containsKey(ana));
    }

    @Test
    @DisplayName("Rejects an unknown client and an unknown entry")
    void rejectsUnknownIds() {
        UUID unknown = UUID.randomUUID();

        assertThrows(ClientNotFoundException.class, () -> account.charge(unknown, BigDecimal.TEN, "Pedido"));
        assertThrows(ClientNotFoundException.class, () -> account.statement(unknown));
        assertThrows(AccountEntryNotFoundException.class, () -> account.reverse(jane, unknown, "Erro"));
    }

    @Test
    @DisplayName("Does not reverse an entry through another client's account")
    void rejectsReversingAnotherClientsEntry() {
        AccountEntry janesCharge = account.charge(jane, new BigDecimal("30.00"), "Pedido");

        assertThrows(AccountEntryNotFoundException.class,
                () -> account.reverse(john, janesCharge.getId(), "Erro"));
        assertEquals(new BigDecimal("30.00"), account.balance(jane));
        assertEquals(new BigDecimal("0.00"), account.balance(john));
    }

    @Test
    @DisplayName("The database refuses to update or delete an entry")
    void databaseKeepsLedgerAppendOnly() {
        UUID id = account.charge(jane, new BigDecimal("30.00"), "Pedido").getId();

        assertThrows(DataAccessException.class,
                () -> jdbc.update("UPDATE account_entries SET amount = 1 WHERE id = ?", id));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("DELETE FROM account_entries WHERE id = ?", id));
        assertEquals(new BigDecimal("30.00"), account.balance(jane));
    }

    @Test
    @DisplayName("The database refuses entries with the wrong sign for their type")
    void databaseEnforcesSigns() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO account_entries (id, client_id, entry_type, amount, payment_method, effective_date, recorded_at)
                VALUES (?, ?, 'PAYMENT', 10.00, 'PIX', CURRENT_DATE, LOCALTIMESTAMP)""", UUID.randomUUID(), jane));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO account_entries (id, client_id, entry_type, amount, description, effective_date, recorded_at)
                VALUES (?, ?, 'CHARGE', -10.00, 'Pedido', CURRENT_DATE, LOCALTIMESTAMP)""", UUID.randomUUID(), jane));
    }

    @Test
    @DisplayName("A discount on the balance lowers the debt: owes 330, courtesy of 50, owes 280")
    void discountLowersDebt() {
        account.charge(jane, new BigDecimal("330.00"), "Pedidos do mês");

        AccountEntry discount = account.grantDiscount(jane, new BigDecimal("50.00"), "Ajudou na organização");

        assertEquals(EntryType.DISCOUNT, discount.getType());
        AccountStatement statement = account.statement(jane);
        assertEquals(new BigDecimal("280.00"), statement.balance());
        assertEquals(new BigDecimal("50.00"), statement.totalDiscounts());
    }

    @Test
    @DisplayName("A discount may settle the whole debt but never exceed it")
    void discountIsLimitedToDebt() {
        account.charge(jane, new BigDecimal("30.00"), "Pedido");

        assertRule(AccountRule.DISCOUNT_EXCEEDS_DEBT, () -> account.grantDiscount(jane, new BigDecimal("30.01"), "Demais"));
        assertRule(AccountRule.DISCOUNT_EXCEEDS_DEBT, () -> account.grantDiscount(john, BigDecimal.ONE, "Sem dívida"));

        account.grantDiscount(jane, new BigDecimal("30.00"), "Integral");
        assertEquals(new BigDecimal("0.00"), account.balance(jane));
    }

    @Test
    @DisplayName("A reversed discount no longer counts as received")
    void reversedDiscountIsNotCounted() {
        account.charge(jane, new BigDecimal("100.00"), "Pedido");
        AccountEntry discount = account.grantDiscount(jane, new BigDecimal("20.00"), "Promo");

        account.reverse(jane, discount.getId(), "Pedido cancelado");

        AccountStatement statement = account.statement(jane);
        assertEquals(new BigDecimal("100.00"), statement.balance());
        assertEquals(new BigDecimal("0.00"), statement.totalDiscounts());
    }

    @Test
    @DisplayName("The database refuses a discount that raises the debt")
    void databaseEnforcesDiscountSign() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO account_entries (id, client_id, entry_type, amount, description, effective_date, recorded_at)
                VALUES (?, ?, 'DISCOUNT', 10.00, 'Errado', CURRENT_DATE, LOCALTIMESTAMP)""", UUID.randomUUID(), jane));
    }
}
