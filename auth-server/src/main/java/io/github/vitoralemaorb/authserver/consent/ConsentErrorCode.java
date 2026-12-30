package io.github.vitoralemaorb.authserver.consent;

// Códigos oficiais do Open Finance Brasil para os 422. Em português porque são do padrão.
public enum ConsentErrorCode {
    COMBINACAO_PERMISSOES_INCORRETA,
    CONSENTIMENTO_EM_STATUS_REJEITADO, // só na revogação; os outros são da criação
    DATA_EXPIRACAO_INVALIDA,
    ERRO_NAO_MAPEADO // o padrão manda usar quando não há um código específico, como no CPF
}
