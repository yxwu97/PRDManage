package com.prdmanage.module.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class TrustedSourceAddressTest {

    @Test
    void ignoresClientHeadersUnlessLoopbackProxyWasExplicitlyEnabled() {
        var local = request("127.0.0.1", "192.0.2.42");
        assertThat(new TrustedSourceAddress(false).resolve(local)).isEqualTo("127.0.0.1");
        assertThat(new TrustedSourceAddress(true).resolve(local)).isEqualTo("192.0.2.42");
        assertThat(new TrustedSourceAddress(true).resolve(request("192.0.2.10", "192.0.2.42")))
                .isEqualTo("192.0.2.10");
    }

    @Test
    void rejectsAnInvalidProxyAddress() {
        assertThat(new TrustedSourceAddress(true).resolve(request("127.0.0.1", "example.invalid")))
                .isEqualTo("127.0.0.1");
    }

    private MockHttpServletRequest request(String remote, String header) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(remote);
        request.addHeader("X-Real-IP", header);
        return request;
    }
}
