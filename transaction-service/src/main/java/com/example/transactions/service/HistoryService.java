package com.example.transactions.service;

import com.example.platform.security.Caller;
import com.example.platform.web.ServiceException;
import com.example.transactions.model.Transaction;
import com.example.transactions.repository.TransactionStore;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Same access rule as account-service: customers see only their own accounts, and anything
 * else looks like it doesn't exist. Admins see everything.
 */
@Service
public class HistoryService {

    private final TransactionStore store;

    public HistoryService(TransactionStore store) {
        this.store = store;
    }

    @Transactional(readOnly = true)
    public List<Transaction> history(Caller caller, UUID accountId) {
        var owner = store.findOwner(accountId).orElseThrow(() -> new AccountNotFound(accountId));
        var allowed = caller.isAdmin() || owner.map(caller.userId()::equals).orElse(false);
        if (!allowed) {
            throw new AccountNotFound(accountId);
        }
        return store.findByAccountId(accountId);
    }

    public static final class AccountNotFound extends ServiceException {
        public AccountNotFound(UUID id) {
            super(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", null, "Account " + id + " does not exist");
        }
    }
}
