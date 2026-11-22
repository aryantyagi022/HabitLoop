package com.habitloop.integration.web;

import com.habitloop.integration.service.IngestionService;
import com.habitloop.integration.web.Dtos.PartnerEventDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Public endpoint for partners; authenticated by HMAC signature instead of a user JWT. */
@RestController
@RequestMapping("/api/webhooks")
@Tag(name = "Partner webhooks")
public class WebhookController {
    private final IngestionService ingestion;

    public WebhookController(IngestionService ingestion) {
        this.ingestion = ingestion;
    }

    @PostMapping(value = "/{provider}/{connectionId}", consumes = "application/json")
    @Operation(summary = "Receive a partner event",
            description = "Requires X-Partner-Signature: sha256=<hex HMAC-SHA256(secret, body)> and an Idempotency-Key. "
                    + "Returns 202 for new events, 200 with duplicate=true for replays.")
    public ResponseEntity<PartnerEventDto> receive(@PathVariable String provider, @PathVariable UUID connectionId,
                                                   @RequestBody byte[] body,
                                                   @RequestHeader(value = "X-Partner-Signature", required = false) String signature,
                                                   @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        PartnerEventDto dto = ingestion.receiveWebhook(provider, connectionId, body, signature, key);
        return ResponseEntity.status(dto.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED).body(dto);
    }
}
