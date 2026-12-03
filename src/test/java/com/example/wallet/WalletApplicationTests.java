package com.example.wallet;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:wallet-tests")
@AutoConfigureMockMvc
class WalletApplicationTests {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private AccountService accountService;

    @Test
    void createsDepositsAndReadsTheUpdatedBalance() throws Exception {
        long id = createAccount();
        fund(id, 500);
        assertBalance(id, 500);

        mvc.perform(post("/accounts/{id}/deposit", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Amount must be positive"));
    }

    private long createAccount() throws Exception {
        String body = mvc.perform(post("/accounts"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value(0))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").longValue();
    }

    private void fund(long id, int amount) throws Exception {
        mvc.perform(post("/accounts/{id}/deposit", id)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":%d}".formatted(amount)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(amount));
    }

    private void assertBalance(long id, int balance) throws Exception {
        mvc.perform(get("/accounts/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(balance));
    }

    @Test
    void returnsJsonErrorsForUnknownAccounts() throws Exception {
        mvc.perform(get("/accounts/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isString());
        mvc.perform(post("/accounts/{id}/deposit", Long.MAX_VALUE)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isString());
    }

    @Test
    void successfulTransfer() throws Exception {
        long fromId = createAccount();
        long toId = createAccount();
        fund(fromId, 10_000);

        transfer(fromId, toId, 3_000)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromBalance").value(7_000))
                .andExpect(jsonPath("$.toBalance").value(3_000));
        assertBalance(fromId, 7_000);
        assertBalance(toId, 3_000);
    }

    @Test
    void refusedTransferLeavesBalancesUnchanged() throws Exception {
        // Create the destination first so the transaction must roll back its credit.
        long toId = createAccount();
        long fromId = createAccount();
        fund(fromId, 1_000);

        transfer(fromId, toId, 5_000)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Insufficient funds"));
        assertBalance(fromId, 1_000);
        assertBalance(toId, 0);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void rejectsNonPositiveTransferAmount(long amount) throws Exception {
        long fromId = createAccount();
        long toId = createAccount();

        transfer(fromId, toId, amount)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Amount must be positive"));
    }

    @Test
    void rejectsSameAccountTransfer() throws Exception {
        long id = createAccount();

        transfer(id, id, 1)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Accounts must differ"));
    }

    @Test
    void rollsBackDebitWhenTheDestinationIsMissing() throws Exception {
        long fromId = createAccount();
        fund(fromId, 500);

        transfer(fromId, Long.MAX_VALUE, 300)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").isString());
        assertBalance(fromId, 500);
    }

    @Test
    void concurrentTransfersConserveMoney() throws Exception {
        long[] ids = {createAccount(), createAccount(), createAccount()};
        for (long id : ids) {
            fund(id, 10_000);
        }

        var random = new Random(42);
        var ready = new CountDownLatch(16);
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(16);
        List<Future<Boolean>> transfers = new ArrayList<>();
        try {
            for (int i = 0; i < 300; i++) {
                int from = random.nextInt(ids.length);
                int to = (from + 1 + random.nextInt(ids.length - 1)) % ids.length;
                long amount = 1 + random.nextInt(2_000);
                transfers.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        accountService.transfer(ids[from], ids[to], amount);
                        return true;
                    } catch (ResponseStatusException exception) {
                        if (exception.getStatusCode().value() == 409
                                && "Insufficient funds".equals(exception.getReason())) {
                            return false;
                        }
                        throw exception;
                    }
                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS), "Workers did not reach the start gate");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            start.countDown();
            int successes = 0;
            for (Future<Boolean> transfer : transfers) {
                if (transfer.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                    successes++;
                }
            }
            assertTrue(successes > 0, "Expected at least one successful transfer");
            assertTrue(successes < transfers.size(), "Expected at least one refused transfer");
        } finally {
            executor.shutdownNow();
        }

        long total = 0;
        for (long id : ids) {
            long balance = accountService.get(id).balance();
            assertTrue(balance >= 0, "Negative balance for account " + id);
            total += balance;
        }
        assertEquals(30_000L, total);
    }

    private ResultActions transfer(long fromId, long toId, long amount) throws Exception {
        return mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromId\":%d,\"toId\":%d,\"amount\":%d}".formatted(fromId, toId, amount)));
    }
}
