package com.methaltech.sacco.accounting;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class RelworxWebhookSignature {
    private RelworxWebhookSignature() {}

    static boolean valid(String header, String secret, String url, String customerReference,
                         String internalReference, String status, Instant now) {
        if (secret == null || secret.isBlank() || header == null || header.length() > 256) return false;
        String timestamp = null;
        String digest = null;
        for (String part : header.split(",")) {
            String value = part.trim();
            if (value.startsWith("t=") && timestamp == null) timestamp = value.substring(2);
            else if (value.startsWith("v=") && digest == null) digest = value.substring(2);
            else return false;
        }
        if (timestamp == null || !timestamp.matches("[0-9]{1,12}") || digest == null
                || !digest.matches("[a-fA-F0-9]{64}")) return false;
        Instant signedAt = Instant.ofEpochSecond(Long.parseLong(timestamp));
        if (signedAt.isBefore(now.minus(Duration.ofMinutes(15))) || signedAt.isAfter(now.plusSeconds(60))) {
            return false;
        }
        String signed = url + timestamp + "customer_reference" + customerReference
                + "internal_reference" + internalReference + "status" + status;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8)),
                    HexFormat.of().parseHex(digest));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not verify Relworx signature.", exception);
        }
    }
}
