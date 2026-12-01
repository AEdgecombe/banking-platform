package com.example.service;

import com.example.model.Account;
import com.example.platform.security.Caller;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Who may see or move money on which account. Customers only reach their own accounts; an
 * account that belongs to someone else looks exactly like one that doesn't exist, so account
 * IDs can't be probed. Admins reach everything.
 *
 * Kept apart from AccountService so the check never sits behind @Cacheable: a cache hit
 * would skip it.
 */
@Service
public class AccountAccess {

    private final AccountService accounts;

    public AccountAccess(AccountService accounts) {
        this.accounts = accounts;
    }

    /** The account, if the caller may use it. Otherwise AccountNotFound. */
    public Account require(Caller caller, UUID accountId) {
        var account = accounts.getAccount(accountId);
        if (!canSee(caller, account)) {
            throw new BankingException.AccountNotFound(accountId);
        }
        return account;
    }

    public boolean canSee(Caller caller, Account account) {
        return caller.isAdmin() || caller.userId().equals(account.ownerId());
    }

    public List<Account> visibleAccounts(Caller caller) {
        return caller.isAdmin() ? accounts.listAccounts() : accounts.listAccountsOwnedBy(caller.userId());
    }
}
