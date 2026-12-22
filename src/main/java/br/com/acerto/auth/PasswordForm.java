package br.com.acerto.auth;

import lombok.Getter;
import lombok.Setter;

/** What the change-password page submits. No toString, so no password can reach a log. */
@Getter
@Setter
public class PasswordForm {

    private String currentPassword;
    private String newPassword;
    private String newPasswordConfirmation;
}
