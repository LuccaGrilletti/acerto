package br.com.acerto.menu;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.UUID;

@ResponseStatus(value = HttpStatus.NOT_FOUND)
public class DishNotFoundException extends RuntimeException {
    public DishNotFoundException(UUID id) {
        super("Dish not found: " + id);
    }
}
