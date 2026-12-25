package com.irrigation.platform.command;

import com.irrigation.platform.command.CommandDtos.CommandSummary;
import com.irrigation.platform.command.CommandDtos.IssueCommandRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/devices/{deviceId}/commands")
public class CommandController {

    private final CommandService commandService;

    public CommandController(CommandService commandService) {
        this.commandService = commandService;
    }

    @GetMapping
    public List<CommandSummary> listCommands(@PathVariable String deviceId) {
        return commandService.listRecentCommands(deviceId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CommandSummary issueCommand(
            @PathVariable String deviceId,
            @Valid @RequestBody IssueCommandRequest request
    ) {
        return commandService.issueCommand(deviceId, request);
    }
}
