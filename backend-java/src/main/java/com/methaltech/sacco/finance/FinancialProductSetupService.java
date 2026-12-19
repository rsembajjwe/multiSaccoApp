package com.methaltech.sacco.finance;

import static com.methaltech.sacco.finance.FinancialSetupProgress.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinancialProductSetupService {

    private final FinancialProductSetupConfirmationRepository confirmationRepository;
    private final FinancialSetupProgress progress;

    FinancialProductSetupService(
            FinancialProductSetupConfirmationRepository confirmationRepository,
            FinancialSetupProgress progress) {
        this.confirmationRepository = confirmationRepository;
        this.progress = progress;
    }

    public boolean isConfirmed(String tenantId) {
        return tenantId != null && confirmationRepository.existsById(tenantId);
    }

    @Transactional
    public void confirm(String tenantId, String userId) {
        progress.lockTenant(tenantId);
        if (isConfirmed(tenantId)) return;
        var missingSteps = missingSteps(tenantId);
        if (!missingSteps.isEmpty()) {
            var missingLabels = missingSteps.stream().map(STEP_LABELS::get).toList();
            throw new IllegalStateException("Complete these SACCO setup steps first: "
                    + String.join(", ", missingLabels) + ".");
        }
        confirmationRepository.save(new FinancialProductSetupConfirmation(tenantId, userId));
    }

    private static final Map<String, String> STEP_LABELS = Map.of(
            FUND_SOURCES, "fund sources review",
            WITHDRAWAL_FEES, "withdrawal fees",
            WITHDRAWAL_WINDOW, "withdrawal window",
            LOAN_CHARGE, "loan administration charge");

    public SetupStatus status(String tenantId) {
        return new SetupStatus(isConfirmed(tenantId), missingSteps(tenantId));
    }

    private List<String> missingSteps(String tenantId) {
        var saved = progress.savedSteps(tenantId);
        var steps = new LinkedHashMap<String, Boolean>();
        steps.put(FUND_SOURCES, saved.contains(FUND_SOURCES));
        steps.put(WITHDRAWAL_FEES, saved.contains(WITHDRAWAL_FEES));
        steps.put(WITHDRAWAL_WINDOW, saved.contains(WITHDRAWAL_WINDOW));
        steps.put(LOAN_CHARGE, saved.contains(LOAN_CHARGE));
        return steps.entrySet().stream()
                .filter(step -> !step.getValue()).map(Map.Entry::getKey).toList();
    }

    void acknowledgeFundSources(String tenantId) {
        progress.record(tenantId, FUND_SOURCES);
    }

    public record SetupStatus(boolean confirmed, List<String> missingSteps) {}
}
