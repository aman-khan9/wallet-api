package com.example.wallet;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AccountService {
    private final AccountRepository repository;

    AccountService(AccountRepository repository) {
        this.repository = repository;
    }

    Account create() {
        return repository.create();
    }

    Account get(long id) {
        return repository.find(id).orElseThrow(() -> accountNotFound(id));
    }

    @Transactional
    public Account deposit(long id, long amount) {
        if (amount <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive");
        }
        if (repository.deposit(id, amount) == 0) {
            get(id);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Balance would exceed the maximum");
        }
        return get(id);
    }

    private ResponseStatusException accountNotFound(long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Account " + id + " not found");
    }
}
