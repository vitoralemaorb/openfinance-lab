package io.github.vitoralemaorb.bancoorion.account;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AccountService {

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public AccountResponse findById(UUID accountId) {
        return AccountResponse.from(findAccount(accountId));
    }

    @Transactional(readOnly = true)
    public BalanceResponse findBalance(UUID accountId) {
        return BalanceResponse.from(findAccount(accountId));
    }

    private Account findAccount(UUID accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }
}
