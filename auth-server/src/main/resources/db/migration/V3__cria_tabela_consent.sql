-- V3: cria a tabela de consentimentos, criados pela receptora e autorizados pela cliente.
CREATE TABLE consent (
    id                     UUID         NOT NULL,
    client_id              VARCHAR(100) NOT NULL,
    cpf                    VARCHAR(11)  NOT NULL,
    status                 VARCHAR(30)  NOT NULL,
    expiration_date_time   TIMESTAMPTZ  NOT NULL,
    rejected_by            VARCHAR(10),
    rejection_reason       VARCHAR(40),
    status_updated_at      TIMESTAMPTZ  NOT NULL,
    created_at             TIMESTAMPTZ  NOT NULL,
    version                BIGINT       NOT NULL,

    CONSTRAINT pk_consent PRIMARY KEY (id),
    CONSTRAINT ck_consent_cpf_digits CHECK (cpf ~ '^[0-9]{11}$'),
    CONSTRAINT ck_consent_status CHECK (status IN ('AWAITING_AUTHORISATION', 'AUTHORISED', 'REJECTED')),
    CONSTRAINT ck_consent_rejected_by CHECK (rejected_by IN ('USER', 'ASPSP', 'TPP')),
    -- Só o REJECTED tem quem rejeitou e o motivo; os outros estados não têm nenhum dos dois.
    CONSTRAINT ck_consent_rejection CHECK (
        (status = 'REJECTED' AND rejected_by IS NOT NULL AND rejection_reason IS NOT NULL)
        OR (status <> 'REJECTED' AND rejected_by IS NULL AND rejection_reason IS NULL)
    )
);

-- A receptora consulta e revoga os próprios consentimentos.
CREATE INDEX idx_consent_client_id ON consent (client_id);
