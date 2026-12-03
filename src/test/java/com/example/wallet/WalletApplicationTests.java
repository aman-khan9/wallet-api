package com.example.wallet;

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

    private ResultActions transfer(long fromId, long toId, long amount) throws Exception {
        return mvc.perform(post("/transfers").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromId\":%d,\"toId\":%d,\"amount\":%d}".formatted(fromId, toId, amount)));
    }
}
