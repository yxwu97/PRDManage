package com.prdmanage.module.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class TrustedSourceAddress {

    private final boolean trustLoopbackProxy;

    TrustedSourceAddress(@Value("${prdmanage.auth.trust-loopback-proxy:false}") boolean trustLoopbackProxy) {
        this.trustLoopbackProxy = trustLoopbackProxy;
    }

    String resolve(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String proxyValue = request.getHeader("X-Real-IP");
        if (trustLoopbackProxy && loopback(remote) && proxyValue != null && proxyValue.matches("[0-9a-fA-F:.]{2,45}")
                && (proxyValue.contains(":") || proxyValue.contains("."))) {
            try {
                return InetAddress.getByName(proxyValue).getHostAddress();
            } catch (UnknownHostException ignored) {
                return remote;
            }
        }
        return remote;
    }

    private boolean loopback(String address) {
        return "127.0.0.1".equals(address) || "::1".equals(address) || "0:0:0:0:0:0:0:1".equals(address);
    }
}
