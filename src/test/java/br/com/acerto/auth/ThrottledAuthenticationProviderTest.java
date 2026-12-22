package br.com.acerto.auth;

import br.com.acerto.auth.FailureCounter.Limit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.Clock;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ThrottledAuthenticationProviderTest {

    private static final Limit TWO = new Limit(2, Duration.ofMinutes(15));

    private final AuthenticationProvider delegate = mock(AuthenticationProvider.class);
    private final ThrottledAuthenticationProvider provider = new ThrottledAuthenticationProvider(delegate,
            new LoginThrottle(new LoginThrottle.Properties(TWO, TWO, TWO), Clock.systemUTC()));
    private final Authentication login = UsernamePasswordAuthenticationToken.unauthenticated("jane@example.com", "x");

    @Test
    @DisplayName("Once refused, the password is not even checked")
    void refusalSkipsPasswordCheck() {
        when(delegate.authenticate(any())).thenThrow(new BadCredentialsException("wrong"));
        assertThrows(BadCredentialsException.class, () -> provider.authenticate(login));
        assertThrows(BadCredentialsException.class, () -> provider.authenticate(login));

        assertThrows(TooManyLoginAttemptsException.class, () -> provider.authenticate(login));

        verify(delegate, times(2)).authenticate(any());
    }

    @Test
    @DisplayName("An outage does not count against the user")
    void outageDoesNotCount() {
        when(delegate.authenticate(any())).thenThrow(new InternalAuthenticationServiceException("database down"));

        for (int i = 0; i < 5; i++) {
            assertThrows(InternalAuthenticationServiceException.class, () -> provider.authenticate(login));
        }
    }
}
