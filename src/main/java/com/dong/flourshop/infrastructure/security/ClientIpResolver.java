package com.dong.flourshop.infrastructure.security;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.List;

/**
 * Servlet 客户端 IP 解析器：仅当直连对端命中受控 trustedProxies CIDR 时才从右向左解析 X-Forwarded-For。
 */
public class ClientIpResolver {
    private final List<CidrSubnet> trustedProxies;

    public ClientIpResolver(List<String> trustedProxyCidrs) {
        this.trustedProxies = trustedProxyCidrs == null
                ? List.of()
                : trustedProxyCidrs.stream().map(CidrSubnet::parse).toList();
    }

    public String resolve(HttpServletRequest request) {
        String remoteAddr = request == null ? null : request.getRemoteAddr();
        InetAddress peer = parseLiteralIp(remoteAddr);
        if (peer == null) {
            return "unknown";
        }
        String originalPeer = peer.getHostAddress();
        if (!isTrusted(peer)) {
            return originalPeer;
        }
        var headerEnum = request.getHeaders("X-Forwarded-For");
        if (headerEnum == null) {
            return originalPeer;
        }
        String forwarded = String.join(",", Collections.list(headerEnum));
        if (forwarded.isBlank() || forwarded.length() > 2048) {
            return originalPeer;
        }
        String[] hops = forwarded.split(",", -1);
        if (hops.length > 20) {
            return originalPeer;
        }
        InetAddress current = peer;
        for (int i = hops.length - 1; i >= 0 && isTrusted(current); i--) {
            InetAddress hop = parseLiteralIp(hops[i].trim());
            if (hop == null) {
                return originalPeer;
            }
            current = hop;
        }
        return current.getHostAddress();
    }

    private boolean isTrusted(InetAddress address) {
        return trustedProxies.stream().anyMatch(subnet -> subnet.matches(address));
    }

    static InetAddress parseLiteralIp(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        // 仅允许 IPv4 或 IPv6 字面量，严禁触发 DNS 解析。
        if (!trimmed.matches("[0-9.]{7,15}") && !trimmed.contains(":")) {
            return null;
        }
        if (trimmed.contains(":") && !trimmed.matches("[0-9a-fA-F:.]{2,45}")) {
            return null;
        }
        try {
            return InetAddress.getByName(trimmed);
        } catch (UnknownHostException invalid) {
            return null;
        }
    }

    record CidrSubnet(byte[] network, int prefixBits) {
        static CidrSubnet parse(String cidr) {
            if (cidr == null || cidr.isBlank()) {
                throw new IllegalArgumentException("Trusted proxy CIDR must not be blank");
            }
            String[] parts = cidr.trim().split("/", -1);
            if (parts.length > 2) {
                throw new IllegalArgumentException("Invalid CIDR: " + cidr);
            }
            InetAddress address = parseLiteralIp(parts[0]);
            if (address == null) {
                throw new IllegalArgumentException("Trusted proxy must be an IP literal or CIDR: " + cidr);
            }
            byte[] bytes = address.getAddress();
            int maxBits = bytes.length * 8;
            int bits = parts.length == 2 ? Integer.parseInt(parts[1]) : maxBits;
            if (bits < 0 || bits > maxBits) {
                throw new IllegalArgumentException("Invalid CIDR prefix length: " + cidr);
            }
            return new CidrSubnet(bytes, bits);
        }

        boolean matches(InetAddress candidate) {
            byte[] target = candidate.getAddress();
            if (target.length != network.length) {
                return false;
            }
            int fullBytes = prefixBits / 8;
            int remainingBits = prefixBits % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (target[i] != network[i]) {
                    return false;
                }
            }
            if (remainingBits > 0) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                return (target[fullBytes] & mask) == (network[fullBytes] & mask);
            }
            return true;
        }
    }
}
