package io.github.vitoralemaorb.bancoorion.account;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/open-banking/accounts/v1/accounts")
public class AccountController {

    private final AccountService accountService;
    public AccountController (AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/{accountId}")
    public AccountResponse findById(@PathVariable UUID accountId) {
        return accountService.findById(accountId);
    }

    @GetMapping("/{accountId}/balances")
    public BalanceResponse findBalance(@PathVariable UUID accountId) {
        return accountService.findBalance(accountId);
    }
}
