package com.irrigation.platform.command;

import com.irrigation.platform.config.ConfigValidationService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class CommandDtos {

    private CommandDtos() {}

    public record IssueCommandRequest(
            @NotNull CommandType type,
            @Min(1) @Max(ConfigValidationService.MAX_DURATION_SECONDS) Integer durationSeconds,
            @Min(10) @Max(300) Integer ttlSeconds,
            @Size(max = 128) String idempotencyKey
    ) {}

    public record CommandSummary(
            UUID commandId,
            String deviceId,
            CommandType type,
            Integer durationSeconds,
            CommandStatus status,
            Instant expiresAt,
            Instant deliveredAt,
            Instant ackedAt,
            String resultMessage,
            Instant createdAt
    ) {}
}
