-- V5: cria o histórico dos estados do consentimento. Só recebe inclusões: nada é alterado nem apagado.
CREATE TABLE consent_status_history (
    id               UUID        NOT NULL,
    consent_id       UUID        NOT NULL,
    from_status      VARCHAR(30),
    to_status        VARCHAR(30) NOT NULL,
    changed_by       VARCHAR(10) NOT NULL,
    rejection_reason VARCHAR(40),
    changed_at       TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_consent_status_history PRIMARY KEY (id),
    CONSTRAINT fk_consent_status_history_consent FOREIGN KEY (consent_id) REFERENCES consent (id),
    CONSTRAINT ck_consent_status_history_from_status CHECK (
        from_status IS NULL OR from_status IN ('AWAITING_AUTHORISATION', 'AUTHORISED', 'REJECTED')),
    CONSTRAINT ck_consent_status_history_to_status CHECK (
        to_status IN ('AWAITING_AUTHORISATION', 'AUTHORISED', 'REJECTED')),
    CONSTRAINT ck_consent_status_history_changed_by CHECK (changed_by IN ('USER', 'ASPSP', 'TPP')),
    -- Só a criação não tem estado anterior, e nada volta para AWAITING_AUTHORISATION.
    CONSTRAINT ck_consent_status_history_creation CHECK (
        (from_status IS NULL) = (to_status = 'AWAITING_AUTHORISATION')),
    -- Mesma regra da consent: só a ida para REJECTED tem motivo.
    CONSTRAINT ck_consent_status_history_rejection CHECK (
        (to_status = 'REJECTED') = (rejection_reason IS NOT NULL))
);

-- O histórico é sempre lido por consentimento.
CREATE INDEX idx_consent_status_history_consent_id ON consent_status_history (consent_id);
