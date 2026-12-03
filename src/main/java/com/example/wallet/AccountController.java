package com.example.wallet;

import java.net.URI;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/accounts")
class AccountController {
    private final AccountService service;
    private final IdempotencyService idempotency;

    AccountController(AccountService service, IdempotencyService idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @PostMapping
    ResponseEntity<Account> create() {
        Account account = service.create();
        return ResponseEntity.created(URI.create("/accounts/" + account.id())).body(account);
    }

    @PostMapping("/{id}/deposit")
    ResponseEntity<?> deposit(@PathVariable long id, @RequestBody JsonNode request,
            @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        return idempotency.execute(key, "/accounts/" + id + "/deposit", request, () -> deposit(id, request));
    }

    private Account deposit(long id, JsonNode request) {
        JsonNode amount = request.path("amount");
        if (!amount.isIntegralNumber() || !amount.canConvertToLong()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be a whole number of paise");
        }
        return service.deposit(id, amount.longValue());
    }

    @GetMapping("/{id}")
    Account get(@PathVariable long id) {
        return service.get(id);
    }
}
