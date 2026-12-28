package br.com.acerto.account;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
class LedgerConfirmedPayments implements ConfirmedPayments {

    private final AccountEntryRepository repository;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public AccountEntry record(UUID clientId, BigDecimal amount, PaymentMethod method, LocalDate paidOn,
                               String description) {
        return repository.save(
                AccountEntry.payment(clientId, amount, method, paidOn, description, LocalDateTime.now(clock)));
    }
}
