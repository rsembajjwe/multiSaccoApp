#!/bin/sh
set -eu

cd /srv/app/current
COMPOSE="docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml"
POSTGRES_USER="$($COMPOSE exec -T postgres printenv POSTGRES_USER)"
POSTGRES_DB="$($COMPOSE exec -T postgres printenv POSTGRES_DB)"

query() {
    $COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -F '|' -c "$1"
}

echo MIGRATIONS
query "select installed_rank, version, success from flyway_schema_history order by installed_rank desc limit 5;"

echo SOURCES
query "select code, name from sacco_fund_types where tenant_id = 'tenant_hoima' order by code;"

echo PRODUCTS
query "select code, name, product_type, coalesce(ledger_code, '') from financial_products where tenant_id = 'tenant_hoima' order by product_type, code;"

echo PRODUCT_TOTALS
query "select fp.product_type, coalesce(sum(mfb.balance), 0) from financial_products fp left join member_fund_balances mfb on mfb.tenant_id = fp.tenant_id and mfb.fund_code = fp.ledger_code where fp.tenant_id = 'tenant_hoima' group by fp.product_type order by fp.product_type;"

echo LEDGER_TOTALS
query "select fund_code, sum(balance) from member_fund_balances where tenant_id = 'tenant_hoima' group by fund_code order by fund_code;"

echo MEMBER_SOURCE_TOTALS
query "select sum(savings_balance), sum(shares_balance), sum(welfare_balance) from members where tenant_id = 'tenant_hoima';"

echo HEALTH
curl -fsS https://globalntereka.com/api/v1/health
echo
