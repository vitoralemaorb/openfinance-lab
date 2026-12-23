-- V4: cria a tabela das permissões de cada consentimento.
CREATE TABLE consent_permission (
    consent_id UUID        NOT NULL,
    permission VARCHAR(50) NOT NULL,

    CONSTRAINT pk_consent_permission PRIMARY KEY (consent_id, permission),
    CONSTRAINT fk_consent_permission_consent FOREIGN KEY (consent_id) REFERENCES consent (id)
);
