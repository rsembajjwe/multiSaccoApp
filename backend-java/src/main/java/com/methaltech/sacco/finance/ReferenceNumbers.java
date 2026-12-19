package com.methaltech.sacco.finance;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * Generates compact, human-readable references while internal database identifiers remain opaque.
 */
public final class ReferenceNumbers {
    private static final char[] ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int RANDOM_TOKEN_LENGTH = 10;
    private static final int LOAN_TOKEN_HALF_LENGTH = 5;

    public static final String SHORT_TOKEN_PATTERN = "[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{10}";
    public static final String SPLIT_CASH_REFERENCE_PATTERN =
            "(?:SPL-" + SHORT_TOKEN_PATTERN + "|SPLIT-[A-F0-9]{16,32})";

    private ReferenceNumbers() {
    }

    /** Returns a new reference such as {@code LR-7K4M2P9Q6T}. */
    public static String newShortReference(String prefix) {
        String normalizedPrefix = normalizePrefix(prefix);
        StringBuilder token = new StringBuilder(RANDOM_TOKEN_LENGTH);
        for (int index = 0; index < RANDOM_TOKEN_LENGTH; index++) {
            token.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return normalizedPrefix + "-" + token;
    }

    /**
     * Derives a stable member-facing loan code without changing the internal loan primary key.
     */
    public static String loanCode(String internalId) {
        String source = internalId == null ? "" : internalId.trim();
        source = source.replaceFirst("(?i)^loan[_-]?", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]", "");
        if (source.isBlank()) return "LN-UNKNOWN";
        if (source.length() <= LOAN_TOKEN_HALF_LENGTH * 2) return "LN-" + source;
        return "LN-"
                + source.substring(0, LOAN_TOKEN_HALF_LENGTH)
                + source.substring(source.length() - LOAN_TOKEN_HALF_LENGTH);
    }

    public static boolean isSplitCashReference(String reference) {
        return reference != null && reference.matches(SPLIT_CASH_REFERENCE_PATTERN);
    }

    private static String normalizePrefix(String prefix) {
        String normalized = prefix == null ? "" : prefix.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{2,4}")) {
            throw new IllegalArgumentException("Reference prefix must contain two to four letters.");
        }
        return normalized;
    }
}
