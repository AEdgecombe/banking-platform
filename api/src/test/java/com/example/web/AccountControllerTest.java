package com.example.web;

import com.example.model.Account;
import com.example.platform.security.Caller;
import com.example.platform.security.ResourceServerConfig;
import com.example.platform.security.Role;
import com.example.service.AccountAccess;
import com.example.service.AccountService;
import com.example.service.BankingException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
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
@Import(ResourceServerConfig.class)
class AccountControllerTest {

    static final String TEST_SECRET = "test-secret-that-is-at-least-32-characters-long";

    private static final Instant NOW = Instant.parse("2026-01-01T09:00:00Z");
    private static final Caller ADA = new Caller(UUID.randomUUID(), Role.CUSTOMER);

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AccountService service;

    @MockitoBean
    AccountAccess access;

    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        registry.add("banking.jwt.secret", () -> TEST_SECRET);
    }

    /** A request authenticated as the given caller, the same shape TokenService issues. */
    static RequestPostProcessor as(Caller caller) {
        return jwt().jwt(j -> j.subject(caller.userId().toString()).claim("role", caller.role().name()));
    }

    private static Account account(UUID owner, String balance) {
        return new Account(UUID.randomUUID(), owner, "Ada", new BigDecimal(balance), NOW);
    }

    @Test
    void noToken_returns401AsJson() throws Exception {
        mvc.perform(get("/api/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(service, access);
    }

    @Test
    void openAccount_ownedByCaller_returns201WithLocation() throws Exception {
        var account = account(ADA.userId(), "0");
        when(service.openAccount(ADA.userId(), "Ada")).thenReturn(account);

        mvc.perform(post("/api/accounts").with(as(ADA)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerName\":\"Ada\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/accounts/" + account.id()))
                .andExpect(jsonPath("$.balance").value(0.00))
                .andExpect(jsonPath("$.createdAt").value("2026-01-01T09:00:00Z"));
    }

    @Test
    void list_returnsOnlyWhatTheCallerMaySee() throws Exception {
        when(access.visibleAccounts(ADA)).thenReturn(List.of(account(ADA.userId(), "5.00")));

        mvc.perform(get("/api/accounts").with(as(ADA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void missingOwnerName_returnsFieldError() throws Exception {
        mvc.perform(post("/api/accounts").with(as(ADA)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.field").value("ownerName"));
    }

    @Test
    void unknownOrSomeoneElsesAccount_returns404WithCode() throws Exception {
        var id = UUID.randomUUID();
        when(access.require(ADA, id)).thenThrow(new BankingException.AccountNotFound(id));

        mvc.perform(get("/api/accounts/{id}", id).with(as(ADA)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void depositIntoSomeoneElsesAccount_isRejectedBeforeMoneyMoves() throws Exception {
        var id = UUID.randomUUID();
        when(access.require(ADA, id)).thenThrow(new BankingException.AccountNotFound(id));

        mvc.perform(post("/api/accounts/{id}/deposits", id).with(as(ADA)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"10.00\"}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(service);
    }

    @Test
    void deposit_returnsUpdatedAccount() throws Exception {
        var account = account(ADA.userId(), "12.50");
        when(service.deposit(account.id(), new BigDecimal("12.50"))).thenReturn(account);

        mvc.perform(post("/api/accounts/{id}/deposits", account.id()).with(as(ADA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":\"12.50\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(12.50));
    }

    @Test
    void insufficientFunds_returns422() throws Exception {
        var id = UUID.randomUUID();
        when(service.withdraw(eq(id), any())).thenThrow(new BankingException.InsufficientFunds(id));

        mvc.perform(post("/api/accounts/{id}/withdrawals", id).with(as(ADA)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"10.00\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"))
                .andExpect(jsonPath("$.field").value("amount"));
    }

    @Test
    void invalidAmount_returns400WithField() throws Exception {
        var id = UUID.randomUUID();
        when(service.deposit(eq(id), any())).thenThrow(new BankingException.InvalidAmount(new BigDecimal("-1")));

        mvc.perform(post("/api/accounts/{id}/deposits", id).with(as(ADA)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"))
                .andExpect(jsonPath("$.field").value("amount"));
    }

    @Test
    void transferToSomeoneElse_hidesTheirAccount() throws Exception {
        var from = account(ADA.userId(), "70.00");
        var to = account(UUID.randomUUID(), "30.00");
        var transferId = UUID.randomUUID();
        when(service.transfer(from.id(), to.id(), new BigDecimal("30.00")))
                .thenReturn(new AccountService.TransferResult(transferId, from, to));
        when(access.canSee(ADA, to)).thenReturn(false);

        mvc.perform(post("/api/transfers").with(as(ADA)).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toAccountId":"%s","amount":"30.00"}
                                """.formatted(from.id(), to.id())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transferId").value(transferId.toString()))
                .andExpect(jsonPath("$.from.balance").value(70.00))
                .andExpect(jsonPath("$.to").doesNotExist());
    }

    @Test
    void malformedId_returnsJsonNotStackTrace() throws Exception {
        mvc.perform(get("/api/accounts/not-a-uuid").with(as(ADA)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void malformedBody_returnsJsonNotStackTrace() throws Exception {
        mvc.perform(post("/api/accounts").with(as(ADA)).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }
}
