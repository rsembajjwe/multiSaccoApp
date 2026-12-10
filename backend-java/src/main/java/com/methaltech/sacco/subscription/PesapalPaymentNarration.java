package com.methaltech.sacco.subscription;

import java.util.UUID;

final class PesapalPaymentNarration {
    private PesapalPaymentNarration() {}

    static String description(String saccoId, String memberId, String purpose) {
        String details = identifiers(saccoId, memberId, " ") + " " + purpose;
        return details.length() <= 93 ? "Tereka " + details : details;
    }

    static String reference(String prefix, String saccoId, String memberId) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        String ids = identifiers(saccoId, memberId, "-");
        if (prefix.length() + ids.length() + suffix.length() + 2 > 50) {
            ids = safe(saccoId);
        }
        return prefix + "-" + ids + "-" + suffix;
    }

    private static String identifiers(String saccoId, String memberId, String separator) {
        return memberId == null ? safe(saccoId) : safe(saccoId) + separator + safe(memberId);
    }

    private static String safe(String value) {
        return value.replaceAll("[^A-Za-z0-9-]", "-");
    }
}
