package br.com.acerto.auth;

import br.com.acerto.auth.FailureCounter.Limit;
import br.com.acerto.auth.FailureCounter.Outcome;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Clock;
import java.util.Optional;

/**
 * Limits failed logins (ADR-0015) with three counters: per e-mail and network, which stops common
 * guessing without locking the owner out elsewhere; per network, which stops one source trying many
 * accounts; and per e-mail, a higher limit for attacks spread over many networks. The counters are
 * in memory, which fits the single instance of ADR-0003.
 */
@Slf4j
class LoginThrottle {

    @ConfigurationProperties("acerto.login-throttle")
    record Properties(Limit perEmailAndNetwork, Limit perNetwork, Limit perEmail) {

        Properties {
            if (perEmailAndNetwork == null || perNetwork == null || perEmail == null) {
                throw new IllegalArgumentException("All three login limits are required");
            }
        }
    }

    private record EmailAndNetwork(String email, ClientNetwork network) {
    }

    private final FailureCounter<EmailAndNetwork> byEmailAndNetwork;
    private final FailureCounter<ClientNetwork> byNetwork;
    private final FailureCounter<String> byEmail;

    LoginThrottle(Properties properties, Clock clock) {
        this.byEmailAndNetwork = new FailureCounter<>(properties.perEmailAndNetwork(), clock);
        this.byNetwork = new FailureCounter<>(properties.perNetwork(), clock);
        this.byEmail = new FailureCounter<>(properties.perEmail(), clock);
    }

    /**
     * Starts an attempt, counted as a failure until {@link Attempt} says otherwise. Fails if any
     * limit was reached, in which case nothing is counted.
     */
    Attempt start(String typedEmail, String address) {
        Attempt attempt = new Attempt(normalize(typedEmail), ClientNetwork.of(address));
        attempt.reserve();
        return attempt;
    }

    /** Lets an e-mail try again from anywhere, after its password was reset. Networks keep their count. */
    void forgetEmail(String email) {
        byEmail.forget(email);
        byEmailAndNetwork.forgetIf(key -> key.email().equals(email));
    }

    /** Empty when it cannot be anyone's login; such attempts count for the network only. */
    private static Optional<String> normalize(String typedEmail) {
        try {
            return Optional.of(Credentials.normalizeEmail(typedEmail));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    final class Attempt {

        private final Optional<String> email;
        private final ClientNetwork network;

        private Attempt(Optional<String> email, ClientNetwork network) {
            this.email = email;
            this.network = network;
        }

        private void reserve() {
            email.ifPresent(e -> check(byEmailAndNetwork.reserve(new EmailAndNetwork(e, network)), "e-mail and network"));
            try {
                check(byNetwork.reserve(network), "network");
            } catch (TooManyLoginAttemptsException e) {
                releaseEmailAndNetwork();
                throw e;
            }
            try {
                email.ifPresent(e -> check(byEmail.reserve(e), "e-mail"));
            } catch (TooManyLoginAttemptsException e) {
                releaseEmailAndNetwork();
                byNetwork.release(network);
                throw e;
            }
        }

        /**
         * The login worked. Clears this e-mail on this network, but only gives back this attempt in
         * the wider counters: clearing them would let an attacker with an account of their own
         * reset the network's count at will.
         */
        void succeeded() {
            cancel();
            email.ifPresent(e -> byEmailAndNetwork.forget(new EmailAndNetwork(e, network)));
        }

        /** The attempt was never judged (the database was down, for instance), so it does not count. */
        void cancel() {
            releaseEmailAndNetwork();
            byNetwork.release(network);
            email.ifPresent(byEmail::release);
        }

        private void releaseEmailAndNetwork() {
            email.ifPresent(e -> byEmailAndNetwork.release(new EmailAndNetwork(e, network)));
        }

        private void check(Outcome outcome, String limitName) {
            if (outcome == Outcome.ALLOWED) {
                return;
            }
            if (outcome == Outcome.FIRST_REFUSAL) {
                // Never the typed e-mail: people sometimes type their password in that field.
                log.warn("Login attempts refused: limit per {} reached from {}", limitName, network);
            }
            throw new TooManyLoginAttemptsException();
        }
    }
}
