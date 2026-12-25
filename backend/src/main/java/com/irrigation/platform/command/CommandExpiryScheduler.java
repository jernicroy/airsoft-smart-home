package com.irrigation.platform.command;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class CommandExpiryScheduler {

    private final CommandService commandService;

    public CommandExpiryScheduler(CommandService commandService) {
        this.commandService = commandService;
    }

    @Scheduled(fixedDelay = 10_000)
    public void expireCommands() {
        commandService.expireStaleCommands(Instant.now());
    }
}
