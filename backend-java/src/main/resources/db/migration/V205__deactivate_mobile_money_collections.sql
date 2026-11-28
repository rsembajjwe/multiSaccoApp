-- Mobile-money collection remains configured in the data model, but no SACCO
-- may expose it as active until the platform feature switch is enabled.
UPDATE tenants
SET mobile_money_collection_active = FALSE
WHERE mobile_money_collection_active = TRUE;
