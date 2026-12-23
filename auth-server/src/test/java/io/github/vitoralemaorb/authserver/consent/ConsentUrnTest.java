package io.github.vitoralemaorb.authserver.consent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ConsentUrnTest {

    private static final UUID ID = UUID.fromString("7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33");
    private static final String URN = "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33";

    @Test
    @DisplayName("Converte o id em URN e a URN de volta no id")
    void convertsBackAndForth() {
        assertThat(ConsentUrn.of(ID)).isEqualTo(URN);
        assertThat(ConsentUrn.parse(URN)).contains(ID);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "abc",
            "7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33",
            "urn:outra-instituicao:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33",
            "urn:openfinance-lab:1-1-1-1-1",
            "urn:openfinance-lab:7d1f3c2a-9b4e-4f0a-8c6d-2e5b1a9f0c33-extra"
    })
    @DisplayName("Devolve vazio para um texto que não é uma URN válida")
    void returnsEmptyForAnInvalidUrn(String text) {
        assertThat(ConsentUrn.parse(text)).isEmpty();
    }
}
