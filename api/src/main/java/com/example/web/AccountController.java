package com.example.web;

import com.example.platform.security.Caller;
import com.example.service.AccountAccess;
import com.example.service.AccountService;
import com.example.web.ApiModels.AccountResponse;
import com.example.web.ApiModels.AmountRequest;
import com.example.web.ApiModels.OpenAccountRequest;
import com.example.web.ApiModels.TransactionResponse;
import com.example.web.ApiModels.TransferRequest;
import com.example.web.ApiModels.TransferResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class AccountController {

    private final AccountService service;
    private final AccountAccess access;

    public AccountController(AccountService service, AccountAccess access) {
        this.service = service;
        this.access = access;
    }

    @PostMapping("/accounts")
    public ResponseEntity<AccountResponse> open(Caller caller, @Valid @RequestBody OpenAccountRequest request) {
        var account = AccountResponse.from(service.openAccount(caller.userId(), request.ownerName()));
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(account.id()).toUri();
        return ResponseEntity.created(location).body(account);
    }

    @GetMapping("/accounts")
    public List<AccountResponse> list(Caller caller) {
        return access.visibleAccounts(caller).stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/accounts/{id}")
    public AccountResponse get(Caller caller, @PathVariable UUID id) {
        return AccountResponse.from(access.require(caller, id));
    }

    @PostMapping("/accounts/{id}/deposits")
    public AccountResponse deposit(Caller caller, @PathVariable UUID id, @Valid @RequestBody AmountRequest request) {
        access.require(caller, id);
        return AccountResponse.from(service.deposit(id, request.amount()));
    }

    @PostMapping("/accounts/{id}/withdrawals")
    public AccountResponse withdraw(Caller caller, @PathVariable UUID id, @Valid @RequestBody AmountRequest request) {
        access.require(caller, id);
        return AccountResponse.from(service.withdraw(id, request.amount()));
    }

    @GetMapping("/accounts/{id}/transactions")
    public List<TransactionResponse> history(Caller caller, @PathVariable UUID id) {
        access.require(caller, id);
        return service.history(id).stream().map(TransactionResponse::from).toList();
    }

    /** Money can go to anyone's account, but only out of the caller's own. */
    @PostMapping("/transfers")
    public TransferResponse transfer(Caller caller, @Valid @RequestBody TransferRequest request) {
        access.require(caller, request.fromAccountId());
        var result = service.transfer(request.fromAccountId(), request.toAccountId(), request.amount());
        return TransferResponse.from(result, access.canSee(caller, result.to()));
    }
}
