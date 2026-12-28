package io.github.vitoralemaorb.authserver.consent;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.Set;

/**
 * O pedido da receptora. As anotações só conferem se os campos vieram (400);
 * as regras de negócio (datas, agrupamento e CPF) ficam no service (422).
 */
public record CreateConsentRequest(@NotNull @Valid CreateConsentData data) {

    public record CreateConsentData(
            @NotNull @Valid LoggedUser loggedUser,
            @NotEmpty Set<ConsentPermission> permissions,
            @NotNull Instant expirationDateTime
    ) {
    }

    public record LoggedUser(@NotNull @Valid Document document) {
    }

    public record Document(@NotBlank String identification, @NotBlank String rel) {
    }
}
