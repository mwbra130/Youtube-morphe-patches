/*
 * Copyright 2026 Morphe.
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */
package app.morphe.extension.music.patches.jam;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.Base64;

/** Small, Android-independent security and command policy for the desktop transport. */
final class RemoteControlProtocol {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> COMMANDS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "PLAY", "SEEK", "SKIP_NEXT", "SKIP_PREVIOUS",
                    "ADD", "PLAY_NEXT", "REMOVE", "MOVE"
            ))
    );

    private RemoteControlProtocol() {}

    static boolean isAllowedCommand(String operation) {
        return operation != null && COMMANDS.contains(operation);
    }

    static boolean isPairingCode(String code) {
        return code != null && code.matches("[0-9]{6}");
    }

    static String newPairingCode() {
        return String.format(java.util.Locale.US, "%06d", RANDOM.nextInt(1_000_000));
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static boolean equalSecret(String expected, String actual) {
        return expected != null && actual != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }
}
