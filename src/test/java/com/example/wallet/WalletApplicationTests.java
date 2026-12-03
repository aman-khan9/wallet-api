package com.example.wallet;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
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
    void transfersMoneyAndReturnsBothUpdatedBalances() throws Exception {
        long fromId = createAccount();
        long toId = createAccount();
        fund(fromId, 500);
        fund(toId, 100);

        transfer(fromId, toId, 300)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fromBalance").value(200))
                .andExpect(jsonPath("$.toBalance").value(400));
        assertBalance(fromId, 200);
        assertBalance(toId, 400);
    }

    @Test
    void rollsBackCreditWhenTheSourceHasInsufficientFunds() throws Exception {
        long toId = createAccount();
        long fromId = createAccount();
        fund(fromId, 500);
        fund(toId, 100);

        transfer(fromId, toId, 501)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Insufficient funds"));
        assertBalance(fromId, 500);
        assertBalance(toId, 100);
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
