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
    public AccountResponse findById(UUID accountId, String cpf) {
        return AccountResponse.from(findAccount(accountId, cpf));
    }

    @Transactional(readOnly = true)
    public BalanceResponse findBalance(UUID accountId, String cpf) {
        return BalanceResponse.from(findAccount(accountId, cpf));
    }

    @Transactional(readOnly = true)
    public Page<TransactionResponse> findTransactions(UUID accountId, String cpf, LocalDate fromDate,
                                                      LocalDate toDate, Pageable pageable) {
        if (fromDate.isAfter(toDate)) {
            throw new InvalidPeriodException(fromDate, toDate);
        }

        Account account = findAccount(accountId, cpf);

        Instant from = fromDate.atStartOfDay(BANK_ZONE).toInstant();
        Instant to = toDate.atTime(LocalTime.MAX).atZone(BANK_ZONE).toInstant();

        return transactionRepository
                .findByAccountIdAndBookedAtBetween(account.getId(), from, to, pageable)
                .map(TransactionResponse::from);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> findByCustomer(String cpf) {
        return accountRepository.findByCustomerCpf(cpf).stream()
                .map(AccountResponse::from)
                .toList();
    }

    // A conta só é encontrada se for da cliente. Se não for, é como se não existisse: 404.
    private Account findAccount(UUID accountId, String cpf) {
        return accountRepository.findByIdAndCustomerCpf(accountId, cpf)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }
}
