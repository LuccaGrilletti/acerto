package br.com.acerto.auth;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

/**
 * Where a request comes from, as login throttling counts it (ADR-0015): the address on IPv4, the
 * /64 block on IPv6, since one subscriber usually holds a whole block and could otherwise change
 * address on every attempt.
 */
record ClientNetwork(String value) {

    /** Shared by requests without a readable address, so they are still limited. */
    static final ClientNetwork UNKNOWN = new ClientNetwork("unknown");

    private static final int IPV6_PREFIX_BYTES = 8;

    static ClientNetwork of(String address) {
        if (address == null) {
            return UNKNOWN;
        }
        try {
            // Only parses literals: never a DNS lookup.
            InetAddress parsed = InetAddress.ofLiteral(address);
            if (!(parsed instanceof Inet6Address)) {
                return new ClientNetwork(parsed.getHostAddress());
            }
            byte[] prefix = parsed.getAddress();
            Arrays.fill(prefix, IPV6_PREFIX_BYTES, prefix.length, (byte) 0);
            return new ClientNetwork(InetAddress.getByAddress(prefix).getHostAddress() + "/64");
        } catch (IllegalArgumentException | UnknownHostException e) {
            return UNKNOWN;
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
