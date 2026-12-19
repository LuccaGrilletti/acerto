package br.com.acerto.auth;

/**
 * The link does not exist, was already used, was replaced by a newer one, is expired, or its
 * client is deactivated. Deliberately one exception, so the page does not tell which.
 */
public class InvalidAccessLinkException extends RuntimeException {

    public InvalidAccessLinkException() {
        super("Access link is invalid");
    }
}
