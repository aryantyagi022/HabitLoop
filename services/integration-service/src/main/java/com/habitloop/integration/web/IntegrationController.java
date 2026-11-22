package com.habitloop.integration.web;

import com.habitloop.common.security.CurrentUser;
import com.habitloop.integration.service.ConnectionService;
import com.habitloop.integration.service.IngestionService;
import com.habitloop.integration.web.Dtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/integrations")
@Tag(name = "Integrations", description = "Partner/wearable connections and ingestion status")
public class IntegrationController {
    private final ConnectionService connections;
    private final IngestionService ingestion;

    public IntegrationController(ConnectionService connections, IngestionService ingestion) {
        this.connections = connections;
        this.ingestion = ingestion;
    }

    @GetMapping("/providers")
    @Operation(summary = "Supported partners and the metrics each provides")
    public List<ProviderDto> providers() { return connections.providers(); }

    @GetMapping("/connections")
    public List<ConnectionDto> list() { return connections.list(CurrentUser.get()); }

    @PostMapping("/connections")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Link a partner account and map its metrics to habits")
    public ConnectionDto connect(@Valid @RequestBody ConnectRequest req) {
        return connections.connect(CurrentUser.get(), req);
    }

    @PutMapping("/connections/{id}/mappings")
    public ConnectionDto updateMappings(@PathVariable UUID id, @Valid @RequestBody List<@Valid MappingRequest> req) {
        return connections.updateMappings(CurrentUser.get(), id, req);
    }

    @DeleteMapping("/connections/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect(@PathVariable UUID id) { connections.disconnect(CurrentUser.get(), id); }

    @PostMapping("/connections/{id}/test-event")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Simulate a wearable event (goes through the full EventBridge -> Lambda pipeline)")
    public PartnerEventDto simulate(@PathVariable UUID id, @Valid @RequestBody TestEventRequest req) {
        return ingestion.simulate(CurrentUser.get(), id, req);
    }

    @GetMapping("/events")
    @Operation(summary = "Recent partner events with their pipeline status")
    public List<PartnerEventDto> events(@RequestParam(defaultValue = "20") int limit) {
        return connections.recentEvents(CurrentUser.get(), limit);
    }
}
