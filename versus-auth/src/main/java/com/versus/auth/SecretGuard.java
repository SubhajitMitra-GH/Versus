package com.versus.auth;

import java.util.List;
import java.util.Set;

/**
 * Refuses to let a service start with a development placeholder as a real secret.
 *
 * <p>The failure this prevents is quiet and catastrophic: deploy with the default JWT
 * secret still in place and anyone who has read this repository can mint a valid token
 * for any player, including one that does not exist yet. Nothing looks wrong. Nothing
 * logs an error. The system simply has no authentication.
 *
 * <p>Configuration mistakes like this are normally caught by someone remembering. This
 * makes the machine remember instead — the service will not boot, which is loud, early,
 * and impossible to miss.
 */
public final class SecretGuard {

    /** Every placeholder that ships in an application.yml. Add to this, never remove. */
    private static final Set<String> KNOWN_PLACEHOLDERS = Set.of(
            "dev-only-secret-change-me-before-deploying-anywhere-32+",
            "dev-internal-key-change-me",
            "changeme", "change-me", "secret", "password", "versus");

    private SecretGuard() {
    }

    /**
     * @param profileIsProduction whether this is a real deployment. Local development
     *                            keeps the placeholders, which is the entire point of
     *                            having them — nobody should need a secrets manager to
     *                            run the app on their laptop.
     */
    public static void verify(boolean profileIsProduction, List<NamedSecret> secrets) {
        if (!profileIsProduction) {
            return;
        }
        for (NamedSecret secret : secrets) {
            String value = secret.value();

            if (value == null || value.isBlank()) {
                throw new IllegalStateException(fail(secret.name(), "is not set"));
            }
            if (KNOWN_PLACEHOLDERS.contains(value.trim().toLowerCase())) {
                throw new IllegalStateException(fail(secret.name(),
                        "is still the development placeholder from application.yml"));
            }
            if (value.length() < secret.minLength()) {
                throw new IllegalStateException(fail(secret.name(),
                        "is only " + value.length() + " characters; at least "
                                + secret.minLength() + " are required"));
            }
        }
    }

    private static String fail(String name, String problem) {
        return """

                ==========================================================
                REFUSING TO START: %s %s.

                Generate a real value:   openssl rand -hex 32
                Then set it in the environment (see deploy/.env.example).

                Starting with a placeholder secret would mean anyone who
                has read this repository can forge a login for any player.
                ==========================================================
                """.formatted(name, problem);
    }

    public record NamedSecret(String name, String value, int minLength) {
    }
}
