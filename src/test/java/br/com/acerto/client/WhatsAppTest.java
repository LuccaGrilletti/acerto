package br.com.acerto.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WhatsAppTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("Adds the country code to a Brazilian number, keeps one that has it, and drops an incomplete one")
    @CsvSource({
            "11999990000, 5511999990000",
            "1133330000, 551133330000",
            "5511999990000, 5511999990000",
            "55999990000, 5555999990000",
            "999990000, ''",
            "011999990000, ''"
    })
    void recipient(String phone, String expected) {
        assertEquals("https://wa.me/" + expected + "?text=Oi", WhatsApp.linkTo(phone, "Oi"));
    }

    @Test
    @DisplayName("Encodes the message, so a link inside it stays whole")
    void encodesMessage() {
        assertEquals("https://wa.me/5511999990000?text=Ol%C3%A1%21%20http%3A%2F%2Fx%2Fa%3Fb%3D1%26c%0Afim",
                WhatsApp.linkTo("11999990000", "Olá! http://x/a?b=1&c\nfim"));
    }
}
