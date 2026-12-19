package com.methaltech.sacco.member;

import com.methaltech.sacco.finance.TreasuryCashPostingService;
import com.methaltech.sacco.finance.ReceiptNumbers;
import com.methaltech.sacco.identity.User;
import com.methaltech.sacco.tenant.SaccoSettingsService;
import com.methaltech.sacco.tenant.TenantService;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SaccoMemberDuesService {
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");
    private static final String FIELDS =
            "id, billing_year, frequency, amount, payment_method, status, receipt_reference, paid_at";
    private final JdbcTemplate jdbc;
    private final SaccoSettingsService settings;
    private final TenantService tenants;
    private final TreasuryCashPostingService treasury;

    public List<Dues> list(Member member) {
        return jdbc.query("SELECT " + FIELDS + " " + """
                FROM sacco_member_dues WHERE tenant_id = ? AND member_id = ? ORDER BY billing_year DESC
                """, SaccoMemberDuesService::readDues,
                member.getTenantId(), member.getId());
    }

    public List<DuesOverviewRow> overview(String tenantId, List<String> branches, int year) {
        var parameters = new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                .addValue("tenantId", tenantId).addValue("year", year);
        String branchFilter = "";
        if (!branches.isEmpty()) {
            parameters.addValue("branches", branches);
            branchFilter = " AND m.branch_id IN (:branches)";
        }
        return new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc).query("""
                SELECT m.membership_no, m.full_name, d.billing_year, d.frequency, d.status, d.amount
                FROM members m LEFT JOIN LATERAL (
                    SELECT billing_year, frequency, status, amount FROM sacco_member_dues
                    WHERE tenant_id = m.tenant_id AND member_id = m.id
                        AND (billing_year = :year OR (frequency = 'once' AND billing_year < :year))
                    ORDER BY CASE WHEN status = 'paid' AND frequency = 'once' THEN 0
                        WHEN billing_year = :year THEN 1 ELSE 2 END, billing_year DESC
                    LIMIT 1
                ) d ON TRUE
                WHERE m.tenant_id = :tenantId
                """ + branchFilter + " ORDER BY m.membership_no", parameters, (row, index) ->
                new DuesOverviewRow(row.getString(1), row.getString(2), row.getObject(3, Integer.class),
                        row.getString(4), row.getString(5), row.getBigDecimal(6)));
    }

    public record DuesOverviewRow(String membershipNo, String fullName, Integer billingYear, String frequency,
            String status, BigDecimal amount) {}

    @Transactional
    public Dues record(Member member, String method, BigDecimal cashAmount, User actor, String address) {
        String tenantId = member.getTenantId();
        jdbc.queryForObject("SELECT id FROM tenants WHERE id = ? FOR UPDATE", String.class, tenantId);
        int year = LocalDate.now(KAMPALA).getYear();
        var existing = list(member);
        var paid = existing.stream().filter(dues -> "paid".equals(dues.status())
                && (dues.year() == year || "once".equals(dues.frequency()))).findFirst();
        if (paid.isPresent()) {
            throw new IllegalStateException("The member’s SACCO dues are already paid.");
        }
        var current = existing.stream().filter(dues -> dues.year() == year).findFirst().orElse(null);
        if (current == null && existing.stream().anyMatch(dues -> "once".equals(dues.frequency()) && "pending".equals(dues.status()))) {
            throw new IllegalStateException("Resolve the existing one-time dues request first.");
        }
        var rate = settings.memberDuesRates(tenantId).stream()
                .filter(candidate -> candidate.year() == year).findFirst().orElse(null);
        if (current == null && rate == null) throw new IllegalStateException("The Chairperson must set the dues rates for " + year + ".");
        String id = current == null ? "dues_" + UUID.randomUUID() : current.id();
        String frequency = current == null ? rate.frequency() : current.frequency();
        BigDecimal amount = current != null ? current.amount()
                : member.getJoiningDate() != null && member.getJoiningDate().getYear() == year
                        ? rate.newMemberAmount() : rate.continuingMemberAmount();
        if (amount.signum() == 0) throw new IllegalStateException("The configured dues are zero. No payment is required.");
        String receipt = null;
        if ("cash".equals(method)) {
            if (amount.compareTo(cashAmount) != 0) {
                throw new IllegalStateException("The cash amount must match the full SACCO dues of UGX " + amount.toPlainString() + ".");
            }
            if (current != null && Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM sacco_member_dues
                        WHERE id = ? AND mobile_reference IS NOT NULL)
                    """, Boolean.class, current.id()))) {
                throw new IllegalStateException("Resolve the mobile-money request before recording cash.");
            }
            String abbreviation = tenants.findById(tenantId).map(tenant -> tenant.abbreviation()).orElse("SACCO");
            receipt = ReceiptNumbers.newStandalone(abbreviation, "DUES");
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM sacco_member_dues
                        WHERE tenant_id = ? AND UPPER(receipt_reference) = UPPER(?))
                    """, Boolean.class, tenantId, receipt))) {
                throw new IllegalStateException("This cash receipt reference is already in use.");
            }
            treasury.recordCollection(tenantId, member.getId(), amount, receipt,
                    "SACCO member dues " + year, actor, address);
        }
        String status = "cash".equals(method) ? "paid" : "pending";
        return jdbc.queryForObject("""
                INSERT INTO sacco_member_dues (id, tenant_id, member_id, billing_year, frequency,
                    amount, payment_method, status, receipt_reference, paid_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CASE WHEN ? = 'paid' THEN CURRENT_TIMESTAMP END)
                ON CONFLICT (tenant_id, member_id, billing_year) DO UPDATE SET
                    payment_method = EXCLUDED.payment_method, status = EXCLUDED.status,
                    receipt_reference = EXCLUDED.receipt_reference, paid_at = EXCLUDED.paid_at
                RETURNING
                """ + FIELDS, SaccoMemberDuesService::readDues,
                id, tenantId, member.getId(), year, frequency, amount, method, status, receipt, status);
    }

    public Dues pendingMobileDues(Member member, String duesId) {
        return list(member).stream().filter(dues -> dues.id().equals(duesId) && "pending".equals(dues.status())
                && "mobile_money".equals(dues.paymentMethod())).findFirst().orElse(null);
    }

    public String mobileReference(String duesId) {
        return jdbc.queryForObject("SELECT mobile_reference FROM sacco_member_dues WHERE id = ?", String.class, duesId);
    }

    public void setMobileReference(String duesId, String reference) {
        jdbc.update("UPDATE sacco_member_dues SET mobile_reference = ? WHERE id = ?", reference, duesId);
    }

    public String postMobilePayment(Member member, String reference, BigDecimal amount) {
        String receipt = ReceiptNumbers.fromReference(reference);
        return jdbc.query("""
                UPDATE sacco_member_dues SET status = 'paid', paid_at = CURRENT_TIMESTAMP, receipt_reference = ?
                WHERE tenant_id = ? AND member_id = ? AND mobile_reference = ? AND amount = ?
                    AND status = 'pending' AND payment_method = 'mobile_money'
                RETURNING id
                """, (row, index) -> row.getString(1), receipt, member.getTenantId(),
                member.getId(), reference, amount).stream().findFirst().orElse(null);
    }

    private static Dues readDues(ResultSet row, int index) throws SQLException {
        var paidAt = row.getTimestamp("paid_at");
        return new Dues(row.getString("id"), row.getInt("billing_year"), row.getString("frequency"),
                row.getBigDecimal("amount"), row.getString("payment_method"), row.getString("status"),
                row.getString("receipt_reference"), paidAt == null ? null : paidAt.toInstant());
    }

    public record Dues(String id, int year, String frequency, BigDecimal amount, String paymentMethod,
            String status, String receipt, Instant paidAt) {}
}
