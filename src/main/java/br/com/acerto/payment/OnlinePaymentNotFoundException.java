package br.com.acerto.payment;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.UUID;

@ResponseStatus(value = HttpStatus.NOT_FOUND)
public class OnlinePaymentNotFoundException extends RuntimeException {
    public OnlinePaymentNotFoundException(UUID id) {
        super("Online payment not found: " + id);
    }
}
