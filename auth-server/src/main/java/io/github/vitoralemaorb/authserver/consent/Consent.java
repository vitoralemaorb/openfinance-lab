package io.github.vitoralemaorb.authserver.consent;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Entity
@Table(name = "consent")
public class Consent {

    private static final Duration AUTHORISATION_DEADLINE = Duration.ofMinutes(60);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private String clientId;
    private String cpf;

    @Enumerated(EnumType.STRING)
    private ConsentStatus status;

    private Instant expirationDateTime;

    @Enumerated(EnumType.STRING)
    private ConsentActor rejectedBy;

    @Enumerated(EnumType.STRING)
    private RejectionReason rejectionReason;

    private Instant statusUpdatedAt;

    // Vem de fora, e não do @CreationTimestamp: a regra dos 60 minutos depende dele.
    @Column(updatable = false)
    private Instant createdAt;

    // Trava otimista: de duas gravações concorrentes, a segunda falha.
    @Version
    private long version;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "consent_permission", joinColumns = @JoinColumn(name = "consent_id"))
    @Column(name = "permission")
    @Enumerated(EnumType.STRING)
    private Set<ConsentPermission> permissions = new HashSet<>();

    // Só de inclusão: cada mudança de status acrescenta uma linha, gravada junto com o consentimento.
    @OneToMany(mappedBy = "consent", cascade = CascadeType.PERSIST)
    @OrderBy("changedAt")
    private List<ConsentStatusChange> history = new ArrayList<>();

    protected Consent() {
    }

    public Consent(String clientId, String cpf, Set<ConsentPermission> permissions,
                   Instant expirationDateTime, Instant now) {
        this.clientId = clientId;
        this.cpf = cpf;
        this.permissions = new HashSet<>(permissions);
        this.expirationDateTime = expirationDateTime;
        this.createdAt = now;
        changeStatus(ConsentStatus.AWAITING_AUTHORISATION, ConsentActor.TPP, null, now);
    }

    // Toda operação confere o relógio antes do status: um consentimento vencido vira REJECTED
    // e não aceita mais nada.
    public void authorise(Instant now) {
        expireIfNeeded(now);
        requireAwaitingAuthorisation();
        changeStatus(ConsentStatus.AUTHORISED, ConsentActor.USER, null, now);
    }

    // Recusa antes da autorização. Depois dela, o caminho é o revoke.
    public void reject(ConsentActor by, RejectionReason reason, Instant now) {
        expireIfNeeded(now);
        requireAwaitingAuthorisation();
        moveToRejected(by, reason, now);
    }

    // Pedido da cliente pelo aplicativo da receptora: por isso o autor é USER.
    public void revoke(Instant now) {
        expireIfNeeded(now);
        switch (status) {
            case AWAITING_AUTHORISATION ->
                    moveToRejected(ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, now);
            case AUTHORISED ->
                    moveToRejected(ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REVOKED, now);
            case REJECTED -> throw new InvalidConsentStatusException(status);
        }
    }

    // Chamado a cada leitura: num REJECTED, não faz nada em vez de lançar exceção.
    public void expireIfNeeded(Instant now) {
        if (status == ConsentStatus.AWAITING_AUTHORISATION && authorisationDeadlinePassed(now)) {
            moveToRejected(ConsentActor.ASPSP, RejectionReason.CONSENT_EXPIRED, now);
        } else if (status == ConsentStatus.AUTHORISED && now.isAfter(expirationDateTime)) {
            moveToRejected(ConsentActor.ASPSP, RejectionReason.CONSENT_MAX_DATE_REACHED, now);
        }
    }

    public boolean isActive(Instant now) {
        return status == ConsentStatus.AUTHORISED && !now.isAfter(expirationDateTime);
    }

    public boolean belongsTo(String clientId) {
        return this.clientId.equals(clientId);
    }

    public boolean isFor(String cpf) {
        return this.cpf.equals(cpf);
    }

    public Set<String> grantedScopes() {
        return permissions.stream()
                .map(ConsentPermission::getScope)
                .collect(Collectors.toUnmodifiableSet());
    }

    // Vale o prazo que vencer primeiro: os 60 minutos ou a data pedida pela receptora.
    private boolean authorisationDeadlinePassed(Instant now) {
        return now.isAfter(createdAt.plus(AUTHORISATION_DEADLINE)) || now.isAfter(expirationDateTime);
    }

    private void requireAwaitingAuthorisation() {
        if (status != ConsentStatus.AWAITING_AUTHORISATION) {
            throw new InvalidConsentStatusException(status);
        }
    }

    private void moveToRejected(ConsentActor by, RejectionReason reason, Instant now) {
        this.rejectedBy = by;
        this.rejectionReason = reason;
        changeStatus(ConsentStatus.REJECTED, by, reason, now);
    }

    // Único lugar que muda o status: não há como mudá-lo sem registrar no histórico.
    private void changeStatus(ConsentStatus to, ConsentActor actor, RejectionReason reason, Instant now) {
        // Antes de trocar o status: aqui ele ainda é o anterior (null na criação).
        history.add(new ConsentStatusChange(this, status, to, actor, reason, now));
        this.status = to;
        this.statusUpdatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getClientId() {
        return clientId;
    }

    public String getCpf() {
        return cpf;
    }

    public ConsentStatus getStatus() {
        return status;
    }

    public Instant getExpirationDateTime() {
        return expirationDateTime;
    }

    public ConsentActor getRejectedBy() {
        return rejectedBy;
    }

    public RejectionReason getRejectionReason() {
        return rejectionReason;
    }

    public Instant getStatusUpdatedAt() {
        return statusUpdatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Set<ConsentPermission> getPermissions() {
        return Set.copyOf(permissions);
    }

    public List<ConsentStatusChange> getHistory() {
        return List.copyOf(history);
    }
}
