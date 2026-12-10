package com.methaltech.sacco.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

    @Test
    void newMigrationsDoNotMutateProtectedOperationalData() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> migrations = Files.list(MIGRATION_ROOT)) {
            for (Path migration : migrations.toList()) {
                Matcher version = VERSION.matcher(migration.getFileName().toString());
                if (!version.matches() || Integer.parseInt(version.group(1)) <= LAST_REVIEWED_MIGRATION) {
                    continue;
                }
                if (PROTECTED_DML.matcher(Files.readString(migration)).find()) {
                    violations.add(migration.getFileName().toString());
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "New Flyway migrations must not rewrite live member, staff, fund, transaction, or loan data. "
                        + "Use an authenticated and audited application workflow after explicit operator approval: "
                        + String.join(", ", violations));
    }
}
