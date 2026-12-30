package io.github.vitoralemaorb.authserver.consent;

import io.github.vitoralemaorb.authserver.user.AppUser;
import io.github.vitoralemaorb.authserver.user.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.security.Principal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A tela em que a cliente autoriza ou recusa o consentimento. Só mostra: o formulário vai para o
 * /oauth2/authorize, e quem confere e grava a decisão é o {@link ConsentDecisionCustomizer}.
 */
@Controller
public class ConsentPageController {

    private static final Logger log = LoggerFactory.getLogger(ConsentPageController.class);

    private static final String VIEW = "consent";
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").withZone(ZoneId.of("America/Sao_Paulo"));

    private final ConsentService consentService;
    private final AppUserRepository appUserRepository;
    private final RegisteredClientRepository registeredClientRepository;

    public ConsentPageController(ConsentService consentService, AppUserRepository appUserRepository,
                                 RegisteredClientRepository registeredClientRepository) {
        this.consentService = consentService;
        this.appUserRepository = appUserRepository;
        this.registeredClientRepository = registeredClientRepository;
    }

    // Quem manda a cliente para cá é o servidor de autorização, com estes três parâmetros.
    // Vazios por padrão: uma URL incompleta mostra a página de erro, e não o JSON da API.
    @GetMapping("/oauth2/consent")
    public ModelAndView show(@RequestParam(name = "client_id", defaultValue = "") String clientId,
                             @RequestParam(name = "scope", defaultValue = "") String scope,
                             @RequestParam(name = "state", defaultValue = "") String state,
                             Principal principal) {
        Set<String> scopes = new LinkedHashSet<>(List.of(scope.split(" ")));
        RegisteredClient client = clientId.isEmpty() ? null : registeredClientRepository.findByClientId(clientId);
        Optional<AwaitingConsent> found = ConsentScopeValidator.findConsentId(scopes)
                .flatMap(consentId -> consentService.findAwaiting(clientId, consentId));

        if (client == null || state.isEmpty() || found.isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "Este pedido não está mais disponível",
                    "Ele pode ter vencido ou já ter sido respondido. Volte ao aplicativo e comece de novo.");
        }

        AwaitingConsent consent = found.get();
        if (!isForCustomer(consent, principal.getName())) {
            // Não mostra nada do consentimento: ele é de outra pessoa.
            return error(HttpStatus.FORBIDDEN, "Este consentimento foi pedido para outro CPF",
                    "Entre com o usuário do CPF informado no aplicativo, ou volte e comece de novo.");
        }

        return new ModelAndView(VIEW)
                .addObject("clientName", client.getClientName())
                .addObject("permissions", descriptionsOf(consent.permissions()))
                .addObject("expiration", format(consent.expirationDateTime()))
                .addObject("cpf", mask(consent.cpf()))
                .addObject("clientId", clientId)
                .addObject("state", state)
                .addObject("scopes", scopes);
    }

    // Vale antes do GlobalExceptionHandler, que responde em JSON: aqui quem lê é a cliente.
    @ExceptionHandler(Exception.class)
    public ModelAndView handleUnexpected(Exception ex) {
        log.error("Erro inesperado na tela de consentimento", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Algo deu errado",
                "Não foi possível mostrar o pedido. Tente de novo em alguns minutos.");
    }

    // Só para mostrar um erro claro. A conferência que vale é a do ConsentDecisionCustomizer.
    private boolean isForCustomer(AwaitingConsent consent, String username) {
        return appUserRepository.findByUsername(username)
                .map(AppUser::getCpf)
                .filter(consent.cpf()::equals)
                .isPresent();
    }

    private static ModelAndView error(HttpStatus status, String title, String message) {
        ModelAndView view = new ModelAndView(VIEW)
                .addObject("errorTitle", title)
                .addObject("errorMessage", message);
        view.setStatus(status);
        return view;
    }

    // Na ordem do enum, para a lista não mudar de uma tela para outra.
    private static List<String> descriptionsOf(Set<ConsentPermission> permissions) {
        return permissions.stream().sorted().map(ConsentPermission::getDescription).toList();
    }

    private static String format(Instant instant) {
        return DATE_FORMAT.format(instant);
    }

    // 52998224725 vira 529.***.***-25: o bastante para a cliente se reconhecer.
    private static String mask(String cpf) {
        return cpf.substring(0, 3) + ".***.***-" + cpf.substring(9);
    }
}
