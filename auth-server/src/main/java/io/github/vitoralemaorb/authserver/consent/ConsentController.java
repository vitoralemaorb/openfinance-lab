package io.github.vitoralemaorb.authserver.consent;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A porta de entrada da receptora. O escopo consents já foi conferido pela cadeia de segurança. */
@RestController
@RequestMapping("/open-banking/consents/v1/consents")
public class ConsentController {

    private final ConsentService consentService;

    public ConsentController(ConsentService consentService) {
        this.consentService = consentService;
    }

    // No token client_credentials, o sub é o próprio client (finance-hub).
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConsentResponse create(@Valid @RequestBody CreateConsentRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        return consentService.create(jwt.getSubject(), request);
    }

    // String, e não UUID: uma URN inválida precisa virar 404, e não 400.
    @GetMapping("/{consentId}")
    public ConsentResponse find(@PathVariable String consentId, @AuthenticationPrincipal Jwt jwt) {
        return consentService.find(jwt.getSubject(), consentId);
    }

    @DeleteMapping("/{consentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable String consentId, @AuthenticationPrincipal Jwt jwt) {
        consentService.revoke(jwt.getSubject(), consentId);
    }
}
