package io.github.vitoralemaorb.bancoorion.account;

import io.github.vitoralemaorb.bancoorion.transaction.AccountTransactionRepository;
import io.github.vitoralemaorb.bancoorion.transaction.InvalidPeriodException;
import io.github.vitoralemaorb.bancoorion.transaction.TransactionResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

@Service
public class AccountService {

    private static final ZoneId BANK_ZONE = ZoneId.of("America/Sao_Paulo");

    private final AccountRepository accountRepository;
    private final AccountTransactionRepository transactionRepository;

    public AccountService(AccountRepository accountRepository, AccountTransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional(readOnly = true)
    public AccountResponse findById(UUID accountId) {
        return AccountResponse.from(findAccount(accountId));
    }

    @Transactional(readOnly = true)
    public BalanceResponse findBalance(UUID accountId) {
        return BalanceResponse.from(findAccount(accountId));
    }

    @Transactional(readOnly = true)
    public Page<TransactionResponse> findTransactions(UUID accountId, LocalDate fromDate,
                                                      LocalDate toDate, Pageable pageable) {
        if (fromDate.isAfter(toDate)) {
            throw new InvalidPeriodException(fromDate, toDate);
        }

        Account account = findAccount(accountId);

        Instant from = fromDate.atStartOfDay(BANK_ZONE).toInstant();
        Instant to = toDate.atTime(LocalTime.MAX).atZone(BANK_ZONE).toInstant();

        return transactionRepository
                .findByAccountIdAndBookedAtBetween(account.getId(), from, to, pageable)
                .map(TransactionResponse::from);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> findByCustomer(UUID customerId) {
        return accountRepository.findByCustomerId(customerId).stream()
                .map(AccountResponse::from)
                .toList();
    }

    private Account findAccount(UUID accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }
}
