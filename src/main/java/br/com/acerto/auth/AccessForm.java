package br.com.acerto.auth;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

/**
 * What the access-link page submits. The e-mail is only asked for when the client has no user
 * yet. The rules live in {@link Credentials}; the controller turns their failures into messages.
 */
@Getter
@Setter
@ToString(exclude = {"password", "passwordConfirmation"})
public class AccessForm {

    private String email;
    private String password;
    private String passwordConfirmation;
}
