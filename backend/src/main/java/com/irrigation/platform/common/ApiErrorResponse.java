package com.irrigation.platform.common;

import java.time.Instant;
import java.util.List;

public record ApiErrorResponse(
        String status,
        String message,
        List<String> details,
        Instant timestamp
) {
    public static ApiErrorResponse of(String message) {
        return new ApiErrorResponse("ERROR", message, List.of(), Instant.now());
    }

    public static ApiErrorResponse of(String message, List<String> details) {
        return new ApiErrorResponse("ERROR", message, details, Instant.now());
    }
}
