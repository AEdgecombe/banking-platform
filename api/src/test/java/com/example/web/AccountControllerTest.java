package com.example.web;

import com.example.model.Account;
import com.example.security.SecurityConfig;
import com.example.service.AccountService;
import com.example.service.BankingException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccountController.class)
@Import(SecurityConfig.class)
class AccountControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AccountService service;

    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        registry.add("banking.jwt.secret", () -> "test-secret-that-is-at-least-32-characters-long");
    }

    @Test
    void noToken_returns401AsJson() throws Exception {
        mvc.perform(get("/api/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(service);
    }

    @Test
    void openAccount_returns201WithLocation() throws Exception {
        var account = new Account(UUID.randomUUID(), "Ada", BigDecimal.ZERO, Instant.parse("2026-01-01T09:00:00Z"));
        when(service.openAccount("Ada")).thenReturn(account);

        mvc.perform(post("/api/accounts").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerName\":\"Ada\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/accounts/" + account.id()))
                .andExpect(jsonPath("$.balance").value(0.00))
                .andExpect(jsonPath("$.createdAt").value("2026-01-01T09:00:00Z"));
    }

    @Test
    void missingOwnerName_returnsFieldError() throws Exception {
        mvc.perform(post("/api/accounts").with(jwt()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.field").value("ownerName"));
    }

    @Test
    void unknownAccount_returns404WithCode() throws Exception {
        var id = UUID.randomUUID();
        when(service.getAccount(id)).thenThrow(new BankingException.AccountNotFound(id));

        mvc.perform(get("/api/accounts/{id}", id).with(jwt()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void insufficientFunds_returns422() throws Exception {
        var id = UUID.randomUUID();
        when(service.withdraw(eq(id), any())).thenThrow(new BankingException.InsufficientFunds(id));

        mvc.perform(post("/api/accounts/{id}/withdrawals", id).with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"10.00\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.field").value("amount"));
    }

    @Test
    void malformedId_returnsJsonNotStackTrace() throws Exception {
        mvc.perform(get("/api/accounts/not-a-uuid").with(jwt()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void malformedBody_returnsJsonNotStackTrace() throws Exception {
        mvc.perform(post("/api/accounts").with(jwt()).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void deposit_returnsUpdatedAccount() throws Exception {
        var id = UUID.randomUUID();
        var account = new Account(id, "Ada", new BigDecimal("12.50"), Instant.parse("2026-01-01T09:00:00Z"));
        when(service.deposit(id, new BigDecimal("12.50"))).thenReturn(account);

        mvc.perform(post("/api/accounts/{id}/deposits", id).with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"12.50\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(12.50));
    }

    @Test
    void transfer_returnsTransferIdAndBothAccounts() throws Exception {
        var now = Instant.parse("2026-01-01T09:00:00Z");
        var from = new Account(UUID.randomUUID(), "Ada", new BigDecimal("70.00"), now);
        var to = new Account(UUID.randomUUID(), "Grace", new BigDecimal("30.00"), now);
        var transferId = UUID.randomUUID();
        when(service.transfer(from.id(), to.id(), new BigDecimal("30.00")))
                .thenReturn(new AccountService.TransferResult(transferId, from, to));

        mvc.perform(post("/api/transfers").with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toAccountId":"%s","amount":"30.00"}
                                """.formatted(from.id(), to.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transferId").value(transferId.toString()))
                .andExpect(jsonPath("$.from.balance").value(70.00))
                .andExpect(jsonPath("$.to.balance").value(30.00));
    }

    @Test
    void invalidAmount_returns400WithField() throws Exception {
        var id = UUID.randomUUID();
        when(service.deposit(eq(id), any())).thenThrow(new BankingException.InvalidAmount(new BigDecimal("-1")));

        mvc.perform(post("/api/accounts/{id}/deposits", id).with(jwt()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"))
                .andExpect(jsonPath("$.field").value("amount"));
    }
}
