package com.example.wallet;

import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class AccountRepository {
    private final JdbcTemplate jdbc;

    AccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Account create() {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> connection.prepareStatement(
                "INSERT INTO account DEFAULT VALUES", new String[]{"ID"}), key);
        return new Account(key.getKey().longValue(), 0);
    }

    Optional<Account> find(long id) {
        return jdbc.query("SELECT id, balance FROM account WHERE id = ?",
                (row, index) -> new Account(row.getLong("id"), row.getLong("balance")), id)
                .stream().findFirst();
    }

    int deposit(long id, long amount) {
        return jdbc.update("UPDATE account SET balance = balance + ? WHERE id = ? AND balance <= ?",
                amount, id, Long.MAX_VALUE - amount);
    }

    int debit(long id, long amount) {
        return jdbc.update("UPDATE account SET balance = balance - ? WHERE id = ? AND balance >= ?",
                amount, id, amount);
    }
}
