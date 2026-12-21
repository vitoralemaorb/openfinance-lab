package io.github.vitoralemaorb.bancoorion.customer;

/**
 * O token é válido, mas não diz quem é a cliente (falta o claim cpf).
 * Sem a identidade, o banco não sabe de quem são as contas: a resposta é 403.
 */
public class MissingCustomerIdentityException extends RuntimeException {

    public MissingCustomerIdentityException() {
        super("O token de acesso não identifica a cliente: falta o claim cpf.");
    }
}
