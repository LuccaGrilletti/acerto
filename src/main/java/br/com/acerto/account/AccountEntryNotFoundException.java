package br.com.acerto.account;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.UUID;

@ResponseStatus(value = HttpStatus.NOT_FOUND)
public class AccountEntryNotFoundException extends RuntimeException {
    public AccountEntryNotFoundException(UUID id) {
        super("Account entry not found: " + id);
    }
}
