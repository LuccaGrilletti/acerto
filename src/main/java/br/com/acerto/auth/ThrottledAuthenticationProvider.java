package br.com.acerto.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.WebAuthenticationDetails;

/**
 * Puts the login limits (ADR-0015) in front of the provider that checks passwords, so a refused
 * attempt costs neither a query nor a BCrypt hash.
 */
@RequiredArgsConstructor
class ThrottledAuthenticationProvider implements AuthenticationProvider {

    private final AuthenticationProvider delegate;
    private final LoginThrottle throttle;

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        LoginThrottle.Attempt attempt = throttle.start(authentication.getName(), addressOf(authentication));
        try {
            Authentication result = delegate.authenticate(authentication);
            attempt.succeeded();
            return result;
        } catch (AuthenticationServiceException e) {
            // Our failure, not theirs: an outage must not lock everyone out.
            attempt.cancel();
            throw e;
        }
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return delegate.supports(authentication);
    }

    private static String addressOf(Authentication authentication) {
        return authentication.getDetails() instanceof WebAuthenticationDetails details
                ? details.getRemoteAddress()
                : null;
    }
}
