package br.com.acerto.menu;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/** Any day of the week the admin wants a menu for; the service moves it to that week's Monday. */
@Getter
@Setter
public class NewMenuForm {

    @NotNull(message = "Informe um dia da semana do cardápio")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate day;
}
