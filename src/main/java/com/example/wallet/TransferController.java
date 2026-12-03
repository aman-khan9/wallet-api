package com.example.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class TransferController {
    private final AccountService service;
    private final IdempotencyService idempotency;

    TransferController(AccountService service, IdempotencyService idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @PostMapping("/transfers")
    ResponseEntity<?> transfer(@RequestBody JsonNode request,
            @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return idempotency.execute(key, "/transfers", request,
                () -> service.transfer(readLong(request, "fromId"), readLong(request, "toId"),
                        readLong(request, "amount")));
    }

    private long readLong(JsonNode request, String field) {
        JsonNode value = request.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be a whole number");
        }
        return value.longValue();
    }
}
