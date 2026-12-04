alter table financial_transactions add column withdrawal_authorization_reference varchar(120);

create unique index uq_financial_withdrawal_authorization
    on financial_transactions (tenant_id, member_id, withdrawal_authorization_reference)
    where withdrawal_authorization_reference is not null;

create unique index uq_financial_reserved_withdrawal_pending
    on financial_transactions (tenant_id, member_id)
    where status = 'pending_approval' and withdrawal_authorization_reference is not null;
