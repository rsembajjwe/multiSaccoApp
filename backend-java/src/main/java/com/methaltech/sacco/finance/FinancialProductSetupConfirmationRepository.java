package com.methaltech.sacco.finance;

import org.springframework.data.jpa.repository.JpaRepository;

interface FinancialProductSetupConfirmationRepository
        extends JpaRepository<FinancialProductSetupConfirmation, String> {
}
