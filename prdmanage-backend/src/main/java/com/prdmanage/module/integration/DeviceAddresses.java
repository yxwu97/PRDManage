package com.prdmanage.module.integration;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;

final class DeviceAddresses {
    private DeviceAddresses() {}

    static List<String> normalize(String input) {
        if (input == null || input.isBlank()) return List.of();
        return Arrays.stream(input.split("[,，]", -1)).map(String::strip).filter(value -> !value.isEmpty())
                .map(DeviceAddresses::address).distinct().toList();
    }

    private static String address(String value) {
        if (!value.contains(":")) return ipv4(value);
        if (!value.matches("[0-9A-Fa-f:.]+")) throw invalid();
        try {
            return InetAddress.getByName(value).getHostAddress();
        } catch (UnknownHostException failure) {
            throw invalid();
        }
    }

    private static String ipv4(String value) {
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) throw invalid();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (!part.matches("[0-9]{1,3}") || Integer.parseInt(part) > 255) throw invalid();
            parts[i] = Integer.toString(Integer.parseInt(part));
        }
        return String.join(".", parts);
    }

    private static RuntimeException invalid() {
        return IntegrationChecks.field("ipAddresses", "请输入有效 IP 地址，多个地址用逗号分隔");
    }
}
