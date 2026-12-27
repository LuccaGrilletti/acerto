package br.com.acerto.client;

import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;

/** Links that open WhatsApp with a message ready to send; nothing is sent by the system. */
public final class WhatsApp {

    private static final String BRAZIL = "55";
    /** Area code plus an 8-digit landline or a 9-digit mobile number. */
    private static final int SHORTEST_NATIONAL = 10;
    private static final int LONGEST_NATIONAL = 11;

    private WhatsApp() {
    }

    /**
     * Opens the conversation with the phone. A number that is not a complete Brazilian one opens
     * WhatsApp without a recipient, for the admin to pick the contact.
     *
     * @param phone digits only, as {@link Client} stores it
     */
    public static String linkTo(String phone, String message) {
        return "https://wa.me/" + international(phone) + "?text=" + UriUtils.encode(message, StandardCharsets.UTF_8);
    }

    private static String international(String phone) {
        if (isNational(phone)) {
            return BRAZIL + phone;
        }
        return phone.startsWith(BRAZIL) && isNational(phone.substring(BRAZIL.length())) ? phone : "";
    }

    private static boolean isNational(String phone) {
        return phone.length() >= SHORTEST_NATIONAL && phone.length() <= LONGEST_NATIONAL && !phone.startsWith("0");
    }
}
