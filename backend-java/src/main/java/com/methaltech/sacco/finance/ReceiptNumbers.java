package com.methaltech.sacco.finance;

import java.util.Locale;
import java.util.UUID;

/**
 * Creates member-facing receipt numbers without accepting cashier-supplied identifiers.
 *
 * <p>Transaction-backed receipts remain deterministic so the same posted transaction can always
 * be reprinted with the same number. Standalone receipts, such as SACCO membership dues, use a
 * cryptographically strong UUID-derived suffix and are protected by the database uniqueness rule.
 */
public final class ReceiptNumbers {
    private static final int RANDOM_SUFFIX_LENGTH = 12;

    private ReceiptNumbers() {
    }

    public static String fromReference(String reference) {
        if (reference == null || reference.isBlank()) return null;
        String normalized = reference.trim();
        return normalized.regionMatches(true, 0, "RCT-", 0, 4) ? normalized : "RCT-" + normalized;
    }

    public static String newStandalone(String tenantAbbreviation, String category) {
        String tenant = token(tenantAbbreviation, "SACCO");
        String source = token(category, "PAYMENT");
        String suffix = UUID.randomUUID().toString().replace("-", "")
                .substring(0, RANDOM_SUFFIX_LENGTH).toUpperCase(Locale.ROOT);
        return "RCT-" + tenant + "-" + source + "-" + suffix;
    }

    private static String token(String value, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        String normalized = value.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return normalized.isBlank() ? fallback : normalized.substring(0, Math.min(normalized.length(), 16));
    }
}
