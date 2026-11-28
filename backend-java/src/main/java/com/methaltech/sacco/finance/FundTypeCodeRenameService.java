package com.methaltech.sacco.finance;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class FundTypeCodeRenameService {

    private final JdbcTemplate jdbcTemplate;

    FundTypeCodeRenameService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    void renameReferences(String tenantId, String previousCode, String newCode) {
        if (previousCode.equalsIgnoreCase(newCode)) return;

        jdbcTemplate.update(
                "UPDATE member_fund_balances SET fund_code = ? WHERE tenant_id = ? AND LOWER(fund_code) = LOWER(?)",
                newCode, tenantId, previousCode);
        jdbcTemplate.update(
                "UPDATE financial_products SET product_type = ? WHERE tenant_id = ? AND LOWER(product_type) = LOWER(?)",
                newCode, tenantId, previousCode);
        jdbcTemplate.update(
                "UPDATE savings_transfers SET destination_fund_code = ? WHERE tenant_id = ? AND LOWER(destination_fund_code) = LOWER(?)",
                newCode, tenantId, previousCode);
        jdbcTemplate.update(
                "UPDATE financial_transactions SET type = ? WHERE tenant_id = ? AND LOWER(type) = LOWER(?)",
                newCode + "_contribution", tenantId, previousCode + "_contribution");
        jdbcTemplate.update(
                "UPDATE financial_transactions SET type = ? WHERE tenant_id = ? AND LOWER(type) = LOWER(?)",
                newCode + "_deposit", tenantId, previousCode + "_deposit");
    }
}
