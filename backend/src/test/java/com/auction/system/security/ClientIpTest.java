package com.auction.system.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpTest {
    @Test void usesTheAddressNginxDecided() {
        var req = new MockHttpServletRequest();
        req.setRemoteAddr("172.19.0.7");
        req.addHeader("X-Real-IP", "203.0.113.9");
        assertThat(ClientIp.of(req)).isEqualTo("203.0.113.9");
    }

    @Test void ignoresAClientWrittenForwardedFor() {
        var req = new MockHttpServletRequest();
        req.setRemoteAddr("203.0.113.9");
        req.addHeader("X-Forwarded-For", "1.2.3.4");
        assertThat(ClientIp.of(req)).isEqualTo("203.0.113.9");
    }
}
