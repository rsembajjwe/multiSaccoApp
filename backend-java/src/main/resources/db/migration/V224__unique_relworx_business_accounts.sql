CREATE UNIQUE INDEX uq_relworx_business_account
    ON integration_provider_credentials (LOWER(config_value))
    WHERE provider = 'relworx' AND config_key = 'account_no';
