package br.com.acerto.menu;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.UUID;

@ResponseStatus(value = HttpStatus.NOT_FOUND)
public class WeeklyMenuNotFoundException extends RuntimeException {
    public WeeklyMenuNotFoundException(UUID id) {
        super("Weekly menu not found: " + id);
    }
}
