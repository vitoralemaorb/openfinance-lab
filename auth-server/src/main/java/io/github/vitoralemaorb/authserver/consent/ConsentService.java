package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.CreateConsentData;
import io.github.vitoralemaorb.authserver.consent.CreateConsentRequest.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class ConsentService {

    private static final int MAX_MONTHS = 12;
    private static final String CPF_DOCUMENT = "CPF";
    private static final Pattern CPF_FORMAT = Pattern.compile("[0-9]{11}");

    private final ConsentRepository consentRepository;
    private final Clock clock;

    public ConsentService(ConsentRepository consentRepository, Clock clock) {
        this.consentRepository = consentRepository;
        this.clock = clock;
    }

    // O clientId vem do token, e não do corpo: uma receptora não cria consentimento em nome de outra.
    @Transactional
    public ConsentResponse create(String clientId, CreateConsentRequest request) {
        Instant now = clock.instant();
        CreateConsentData data = request.data();
        Document document = data.loggedUser().document();

        // Não confere se o CPF tem usuário: a resposta revelaria quem é cliente.
        validateCpf(document);
        validatePermissions(data.permissions());
        validateExpiration(data.expirationDateTime(), now);

        Consent consent = new Consent(clientId, document.identification(), data.permissions(),
                data.expirationDateTime(), now);
        return ConsentResponse.from(consentRepository.save(consent));
    }

    // Sem readOnly: esta leitura pode gravar a expiração. Sem save: dentro da transação,
    // o Hibernate percebe a mudança e a grava no commit.
    @Transactional
    public ConsentResponse find(String clientId, String consentId) {
        Consent consent = findConsent(clientId, consentId);
        consent.expireIfNeeded(clock.instant());
        return ConsentResponse.from(consent);
    }

    // noRollbackFor: revogar um consentimento vencido dá erro, mas a expiração descoberta aqui precisa ficar gravada.
    @Transactional(noRollbackFor = InvalidConsentStatusException.class)
    public void revoke(String clientId, String consentId) {
        findConsent(clientId, consentId).revoke(clock.instant());
    }

    // Para o pedido de autorização: os escopos que o consentimento dá, ou vazio se ele não existir para
    // este client ou não estiver mais aguardando a cliente. Como no find, pode gravar a expiração.
    @Transactional
    public Optional<Set<String>> findScopesToAuthorise(String clientId, String consentId) {
        return lookUpAwaitingConsent(clientId, consentId).map(Consent::grantedScopes);
    }

    // Para a tela: vazio nos mesmos casos do findScopesToAuthorise.
    @Transactional
    public Optional<AwaitingConsent> findAwaiting(String clientId, String consentId) {
        return lookUpAwaitingConsent(clientId, consentId).map(AwaitingConsent::from);
    }

    // Grava a decisão da cliente e devolve o status final. O CPF é o da cliente logada: se não for o do
    // consentimento, quem recusa é a instituição, mesmo que ela tenha clicado em Autorizar.
    // noRollbackFor: como no revoke, a expiração descoberta aqui precisa ficar gravada.
    @Transactional(noRollbackFor = InvalidConsentStatusException.class)
    public ConsentStatus decide(String clientId, String consentId, String cpf, boolean approved) {
        Consent consent = findConsent(clientId, consentId);
        Instant now = clock.instant();

        if (!consent.isFor(cpf)) {
            consent.reject(ConsentActor.ASPSP, RejectionReason.INTERNAL_SECURITY_REASON, now);
        } else if (approved) {
            consent.authorise(now);
        } else {
            consent.reject(ConsentActor.USER, RejectionReason.CUSTOMER_MANUALLY_REJECTED, now);
        }
        return consent.getStatus();
    }

    // Para a introspecção: se o consentimento ainda vale agora. Como no find, pode gravar a expiração.
    @Transactional
    public boolean isActive(String clientId, String consentId) {
        Instant now = clock.instant();
        Optional<Consent> found = lookUpConsent(clientId, consentId);
        found.ifPresent(consent -> consent.expireIfNeeded(now));
        return found.filter(consent -> consent.isActive(now)).isPresent();
    }

    private Optional<Consent> lookUpAwaitingConsent(String clientId, String consentId) {
        Optional<Consent> found = lookUpConsent(clientId, consentId);
        found.ifPresent(consent -> consent.expireIfNeeded(clock.instant()));
        return found.filter(consent -> consent.getStatus() == ConsentStatus.AWAITING_AUTHORISATION);
    }

    private Consent findConsent(String clientId, String consentId) {
        return lookUpConsent(clientId, consentId)
                .orElseThrow(() -> new ConsentNotFoundException(consentId));
    }

    // O consentimento só é encontrado se for do client. Se não for, é como se não existisse.
    private Optional<Consent> lookUpConsent(String clientId, String consentId) {
        return ConsentUrn.parse(consentId)
                .flatMap(consentRepository::findById)
                .filter(consent -> consent.belongsTo(clientId));
    }

    private static void validateCpf(Document document) {
        if (!CPF_DOCUMENT.equals(document.rel())) {
            throw new InvalidConsentException(ConsentErrorCode.ERRO_NAO_MAPEADO,
                    "O tipo do documento (rel) precisa ser CPF.");
        }
        if (!CPF_FORMAT.matcher(document.identification()).matches()) {
            throw new InvalidConsentException(ConsentErrorCode.ERRO_NAO_MAPEADO,
                    "O CPF precisa ter 11 dígitos, sem pontos nem traço.");
        }
    }

    // Todas as outras permissões dependem da ACCOUNTS_READ: sem listar as contas, não há o que consultar.
    private static void validatePermissions(Set<ConsentPermission> permissions) {
        if (!permissions.contains(ConsentPermission.ACCOUNTS_READ)) {
            throw new InvalidConsentException(ConsentErrorCode.COMBINACAO_PERMISSOES_INCORRETA,
                    "As permissões de saldo e de transações exigem também a ACCOUNTS_READ.");
        }
    }

    private static void validateExpiration(Instant expirationDateTime, Instant now) {
        if (!expirationDateTime.isAfter(now)) {
            throw new InvalidConsentException(ConsentErrorCode.DATA_EXPIRACAO_INVALIDA,
                    "A data de expiração precisa estar no futuro.");
        }
        // O Instant não sabe somar meses, que têm tamanhos diferentes: a conta passa pelo calendário em UTC.
        Instant limit = now.atOffset(ZoneOffset.UTC).plusMonths(MAX_MONTHS).toInstant();
        if (expirationDateTime.isAfter(limit)) {
            throw new InvalidConsentException(ConsentErrorCode.DATA_EXPIRACAO_INVALIDA,
                    "A data de expiração não pode passar de " + MAX_MONTHS + " meses.");
        }
    }
}
