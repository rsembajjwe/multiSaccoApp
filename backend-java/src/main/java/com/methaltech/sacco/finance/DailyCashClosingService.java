package com.methaltech.sacco.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class DailyCashClosingService {
    private final JdbcTemplate jdbc;

    DailyCashClosingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void lockTenant(String tenantId) {
        jdbc.queryForObject("select id from tenants where id = ? for update", String.class, tenantId);
    }

    Totals totals(String tenantId, LocalDate day) {
        return jdbc.queryForObject("""
                select coalesce(sum(case when entry_date < ? then
                           case when direction = 'in' then amount else -amount end else 0 end), 0),
                       coalesce(sum(amount) filter (where entry_date = ? and direction = 'in'), 0),
                       coalesce(sum(amount) filter (where entry_date = ? and direction = 'out'), 0),
                       count(*)
                  from treasury_cash_entries where tenant_id = ? and entry_date <= ?
                """, (row, index) -> new Totals(row.getBigDecimal(1), row.getBigDecimal(2),
                row.getBigDecimal(3), row.getLong(4)), day, day, day, tenantId, day);
    }

    Closing latest(String tenantId, LocalDate day) {
        return jdbc.query("""
                select id, opening_cash, receipts, payouts, actual_cash, ledger_marker, count_note,
                       counted_by, counted_at, reviewed_by, reviewed_at
                  from treasury_cash_closings where tenant_id = ? and closing_date = ?
                 order by counted_at desc, id desc limit 1
                """, (row, i) -> new Closing(row.getString(1), row.getBigDecimal(2),
                row.getBigDecimal(3), row.getBigDecimal(4), row.getBigDecimal(5), row.getString(6),
                row.getString(7), row.getString(8), row.getTimestamp(9).toInstant(), row.getString(10),
                row.getTimestamp(11) == null ? null : row.getTimestamp(11).toInstant()), tenantId, day)
                .stream().findFirst().orElse(null);
    }

    String count(String tenantId, LocalDate day, Totals totals, BigDecimal actual, String note, String actor) {
        String id = "close_" + UUID.randomUUID();
        jdbc.update("""
                insert into treasury_cash_closings (id, tenant_id, closing_date, opening_cash, receipts,
                    payouts, actual_cash, ledger_marker, count_note, counted_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, tenantId, day, totals.opening(), totals.receipts(), totals.payouts(),
                actual, totals.marker(), note, actor);
        return id;
    }

    void review(String tenantId, String id, String actor) {
        jdbc.update("""
                update treasury_cash_closings set reviewed_by = ?, reviewed_at = now()
                 where tenant_id = ? and id = ? and reviewed_by is null
                """, actor, tenantId, id);
    }

    record Totals(BigDecimal opening, BigDecimal receipts, BigDecimal payouts, long entryCount) {
        BigDecimal expected() {
            return opening.add(receipts).subtract(payouts);
        }

        String marker() {
            return opening.stripTrailingZeros() + "|" + receipts.stripTrailingZeros() + "|"
                    + payouts.stripTrailingZeros() + "|" + entryCount;
        }
    }

    record Closing(String id, BigDecimal opening, BigDecimal receipts, BigDecimal payouts,
            BigDecimal actual, String ledgerMarker, String note, String countedBy, Instant countedAt,
            String reviewedBy, Instant reviewedAt) {}
}
