package io.github.vitoralemaorb.bancoorion.account;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    // As contas da cliente, achada pelo CPF (Account → Customer → cpf).
    List<Account> findByCustomerCpf(String cpf);

    // A conta só é encontrada se for da cliente: é o que impede o BOLA.
    Optional<Account> findByIdAndCustomerCpf(UUID id, String cpf);
}
