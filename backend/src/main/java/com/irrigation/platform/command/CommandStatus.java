package com.irrigation.platform.command;

public enum CommandStatus {
    PENDING,
    DELIVERED,
    ACKED,
    REJECTED,
    EXPIRED,
    FAILED
}
