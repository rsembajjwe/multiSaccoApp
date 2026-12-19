package com.methaltech.sacco.finance;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class FinancialSetupProgress {
    public static final String FUND_SOURCES = "fund-sources";
    public static final String WITHDRAWAL_FEES = "withdrawal-fees";
    public static final String WITHDRAWAL_WINDOW = "withdrawal-window";
    public static final String LOAN_CHARGE = "loan-charge";

    private final JdbcTemplate jdbc;

    FinancialSetupProgress(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String tenantId, String step) {
        jdbc.update("""
                INSERT INTO financial_setup_progress (tenant_id, step)
                VALUES (?, ?) ON CONFLICT (tenant_id, step) DO NOTHING
                """, tenantId, step);
    }

    List<String> savedSteps(String tenantId) {
        return jdbc.queryForList(
                "SELECT step FROM financial_setup_progress WHERE tenant_id = ?", String.class, tenantId);
    }

    void lockTenant(String tenantId) {
        jdbc.queryForObject("SELECT id FROM tenants WHERE id = ? FOR UPDATE", String.class, tenantId);
    }
}
