CREATE FUNCTION canonical_ugandan_mobile_phone(phone text)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
PARALLEL SAFE
AS $$
    SELECT CASE
        WHEN compact ~ '^07[0-9]{8}$' THEN '+256' || SUBSTRING(compact FROM 2)
        WHEN compact ~ '^2567[0-9]{8}$' THEN '+' || compact
        WHEN compact ~ '^[+]2567[0-9]{8}$' THEN compact
        ELSE NULL
    END
    FROM (SELECT regexp_replace(btrim(phone), '[() -]', '', 'g') AS compact) normalized;
$$;

CREATE UNIQUE INDEX uq_staff_mobile_per_sacco
    ON users (tenant_id, canonical_ugandan_mobile_phone(phone))
    WHERE canonical_ugandan_mobile_phone(phone) IS NOT NULL;

CREATE UNIQUE INDEX uq_group_official_mobile_per_sacco
    ON group_officials (tenant_id, canonical_ugandan_mobile_phone(phone))
    WHERE canonical_ugandan_mobile_phone(phone) IS NOT NULL;

DROP INDEX uq_group_official_email;
CREATE UNIQUE INDEX uq_group_official_email
    ON group_officials (member_id, lower(btrim(email)))
    WHERE btrim(email) <> '';
