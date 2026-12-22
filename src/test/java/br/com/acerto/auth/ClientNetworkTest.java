package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ClientNetworkTest {

    @Test
    @DisplayName("Each IPv4 address counts on its own")
    void ipv4() {
        assertEquals("203.0.113.7", ClientNetwork.of("203.0.113.7").value());
        assertNotEquals(ClientNetwork.of("203.0.113.7"), ClientNetwork.of("203.0.113.8"));
    }

    @Test
    @DisplayName("IPv6 addresses of the same /64 count together")
    void ipv6() {
        assertEquals(ClientNetwork.of("2001:db8:1:2::1"), ClientNetwork.of("2001:db8:1:2:ffff:1:2:3"));
        assertNotEquals(ClientNetwork.of("2001:db8:1:2::1"), ClientNetwork.of("2001:db8:1:3::1"));
    }

    @Test
    @DisplayName("An IPv4 address written as IPv6 is the same network")
    void ipv4Mapped() {
        assertEquals(ClientNetwork.of("203.0.113.7"), ClientNetwork.of("::ffff:203.0.113.7"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"localhost", "203.0.113.7\nforged log line", "not an address"})
    @DisplayName("Anything that is not an address shares one bucket and is never echoed")
    void unreadable(String address) {
        assertEquals(ClientNetwork.UNKNOWN, ClientNetwork.of(address));
    }
}
