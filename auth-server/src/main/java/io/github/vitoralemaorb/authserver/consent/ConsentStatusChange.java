package io.github.vitoralemaorb.authserver.consent;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// Uma linha do histórico do consentimento. Sem setters: depois de criada, não muda.
@Entity
@Table(name = "consent_status_history")
public class ConsentStatusChange {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "consent_id")
    private Consent consent;

    // Vazio só na criação do consentimento.
    @Enumerated(EnumType.STRING)
    private ConsentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    private ConsentStatus toStatus;

    @Enumerated(EnumType.STRING)
    private ConsentActor changedBy;

    // Preenchido só quando o toStatus é REJECTED.
    @Enumerated(EnumType.STRING)
    private RejectionReason rejectionReason;

    private Instant changedAt;

    protected ConsentStatusChange() {
    }

    // Sem public de propósito: só o Consent, do mesmo pacote, registra uma mudança.
    ConsentStatusChange(Consent consent, ConsentStatus fromStatus, ConsentStatus toStatus,
                        ConsentActor changedBy, RejectionReason rejectionReason, Instant changedAt) {
        this.consent = consent;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.changedBy = changedBy;
        this.rejectionReason = rejectionReason;
        this.changedAt = changedAt;
    }

    public UUID getId() {
        return id;
    }

    public Consent getConsent() {
        return consent;
    }

    public ConsentStatus getFromStatus() {
        return fromStatus;
    }

    public ConsentStatus getToStatus() {
        return toStatus;
    }

    public ConsentActor getChangedBy() {
        return changedBy;
    }

    public RejectionReason getRejectionReason() {
        return rejectionReason;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
