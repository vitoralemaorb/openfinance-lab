package io.github.vitoralemaorb.authserver.consent;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Converte o id do consentimento para a URN que a receptora enxerga, e de volta.
public final class ConsentUrn {

    private static final String PREFIX = "urn:openfinance-lab:";

    // Regex porque o UUID.fromString aceita textos incompletos, como "1-1-1-1-1".
    private static final Pattern FORMAT = Pattern.compile(
            PREFIX + "([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})");

    private ConsentUrn() {
    }

    public static String of(UUID id) {
        return PREFIX + id;
    }

    public static Optional<UUID> parse(String urn) {
        if (urn == null) {
            return Optional.empty();
        }
        Matcher matcher = FORMAT.matcher(urn);
        return matcher.matches() ? Optional.of(UUID.fromString(matcher.group(1))) : Optional.empty();
    }
}
