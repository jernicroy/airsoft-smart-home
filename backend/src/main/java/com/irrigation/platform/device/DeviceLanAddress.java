package com.irrigation.platform.device;

import com.irrigation.platform.common.DomainException;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

public final class DeviceLanAddress {
    private static final String OCTET = "(?:0|[1-9][0-9]?|1[0-9]{2}|2[0-4][0-9]|25[0-5])";
    private static final Pattern PRIVATE_IP = Pattern.compile(
            "(?:10[.]" + OCTET + "|172[.](?:1[6-9]|2[0-9]|3[01])|192[.]168)(?:[.]" + OCTET + "){2}"
    );

    private DeviceLanAddress() {}

    public static String fixedIp(String value) {
        if (value == null || value.isBlank()) return null;
        String address = value.trim();
        if (!PRIVATE_IP.matcher(address).matches()) {
            throw new DomainException(HttpStatus.BAD_REQUEST, "Enter a private IPv4 address such as 192.168.1.20.");
        }
        return address;
    }

    public static String targetIp(String fixedIp, String reportedIp) {
        String candidate = fixedIp != null ? fixedIp : reportedIp;
        return candidate != null && PRIVATE_IP.matcher(candidate).matches() ? candidate : null;
    }
}
