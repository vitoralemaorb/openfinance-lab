package io.github.vitoralemaorb.bancoorion.account;

import io.github.vitoralemaorb.bancoorion.transaction.TransactionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Contas", description = "Contas, saldo e extrato do cliente")
@RestController
@RequestMapping("/open-banking/accounts/v1/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @Operation(summary = "Consulta os dados cadastrais de uma conta")
    @ApiResponse(responseCode = "404", description = "Conta não encontrada",
            content = @Content(mediaType = "application/problem+json",
                    schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/{accountId}")
    public AccountResponse findById(@PathVariable UUID accountId) {
        return accountService.findById(accountId);
    }

    @Operation(summary = "Consulta o saldo disponível de uma conta")
    @ApiResponse(responseCode = "404", description = "Conta não encontrada",
            content = @Content(mediaType = "application/problem+json",
                    schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/{accountId}/balances")
    public BalanceResponse findBalance(@PathVariable UUID accountId) {
        return accountService.findBalance(accountId);
    }

    @Operation(summary = "Consulta o extrato de uma conta por período",
            description = "As datas são dias no horário de Brasília, incluindo o início e o fim. "
                    + "O resultado é paginado, da transação mais recente para a mais antiga.")
    @ApiResponse(responseCode = "400", description = "Período inválido ou paginação fora dos limites",
            content = @Content(mediaType = "application/problem+json",
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Conta não encontrada",
            content = @Content(mediaType = "application/problem+json",
                    schema = @Schema(implementation = ProblemDetail.class)))
    @GetMapping("/{accountId}/transactions")
    public PagedModel<TransactionResponse> findTransactions(
            @PathVariable UUID accountId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {

        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "bookedAt"));
        return new PagedModel<>(accountService.findTransactions(accountId, fromDate, toDate, pageRequest));
    }

    // PROVISÓRIO: na Etapa C, o cliente virá do token (claim do JWT), e não de um cabeçalho.
    @Operation(summary = "Lista as contas do cliente",
            description = "Provisório: o cliente é informado pelo cabeçalho X-Customer-Id. No futuro, ele virá do token de acesso.")
    @GetMapping
    public List<AccountResponse> findByCustomer(@RequestHeader("X-Customer-Id") UUID customerId) {
        return accountService.findByCustomer(customerId);
    }
}
