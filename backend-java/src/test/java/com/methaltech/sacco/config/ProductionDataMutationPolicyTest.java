package com.methaltech.sacco.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Prevents new Flyway releases from silently rewriting live membership, staff, or financial records.
 * Operational data changes must go through authenticated, audited application actions instead.
 */
class ProductionDataMutationPolicyTest {

    // V203 performed the reviewed KYC activation transition and V217 repaired reviewed default-product
    // allocations. Keep this boundary at the last explicitly reviewed historical migration so any later
    // operational-data rewrite fails the release gate.
    private static final int LAST_REVIEWED_MIGRATION = 217;
    private static final Path MIGRATION_ROOT = Path.of("src/main/resources/db/migration");
    private static final Pattern VERSION = Pattern.compile("^V(\\d+)__.*\\.sql$");
    private static final Pattern PROTECTED_DML = Pattern.compile(
            "(?is)\\b(?:update|insert\\s+into|delete\\s+from|truncate(?:\\s+table)?)\\s+"
                    + "(?:public\\.)?(?:members|users|member_fund_balances|financial_accounts|"
                    + "financial_transactions|loans|loan_repayments|fund_types)\\b");
    // These reviewed exceptions are pinned to their normalized SHA-256 digest. Any content change
    // therefore reopens the release gate instead of silently broadening an approved data repair.
    private static final Map<String, String> REVIEWED_PROTECTED_MIGRATIONS = Map.of(
            "V250__remove_synthetic_self_registration_member.sql",
            "491965b510aa00b43de190986b09d17169bf6cda83fdf5b57fc724af7409829f",
            "V251__automated_receipts_and_bank_slips.sql",
            "08f96ba5d12ca168347bf5f39e939b386ff496a2d87aba879983aa32c60c8099",
            "V254__loan_repayment_reversals.sql",
            "1714a8638956dc851c1bcc19dc794b8980c952eb322ac03cc864f0f6f4d6c20c");

    @Test
    void newMigrationsDoNotMutateProtectedOperationalData() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> migrations = Files.list(MIGRATION_ROOT)) {
            for (Path migration : migrations.toList()) {
                Matcher version = VERSION.matcher(migration.getFileName().toString());
                if (!version.matches() || Integer.parseInt(version.group(1)) <= LAST_REVIEWED_MIGRATION) {
                    continue;
                }
                String filename = migration.getFileName().toString();
                String sql = normalizedSql(migration);
                if (PROTECTED_DML.matcher(sql).find()) {
                    String reviewedDigest = REVIEWED_PROTECTED_MIGRATIONS.get(filename);
                    String actualDigest = sha256(sql);
                    if (!actualDigest.equals(reviewedDigest)) {
                        violations.add(filename + (reviewedDigest == null ? " (not reviewed)" : " (reviewed content changed)"));
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "New Flyway migrations must not rewrite live member, staff, fund, transaction, or loan data. "
                        + "Use an authenticated and audited application workflow after explicit operator approval: "
                        + String.join(", ", violations));
    }

    private static String normalizedSql(Path migration) throws IOException {
        return Files.readString(migration).replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
