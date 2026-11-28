package com.methaltech.sacco.accounting;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Period;

final class AssetValuation {

    private AssetValuation() {
    }

    static BigDecimal netBookValue(Asset asset) {
        return netBookValue(asset, valuationDate(asset));
    }

    static BigDecimal netBookValue(Asset asset, LocalDate asOfDate) {
        if (usesAdjustedBasis(asset, asOfDate)) return adjustedCarryingValue(asset, asOfDate);
        return asset.getCost().subtract(originalAccumulatedDepreciation(asset, asOfDate)).max(asset.getSalvageValue());
    }

    static BigDecimal carryingValue(Asset asset) {
        if ("disposed".equals(asset.getStatus())) return BigDecimal.ZERO.setScale(2);
        return netBookValue(asset);
    }

    static BigDecimal accumulatedDepreciation(Asset asset) {
        return accumulatedDepreciation(asset, valuationDate(asset));
    }

    static BigDecimal accumulatedDepreciation(Asset asset, LocalDate asOfDate) {
        if (!usesAdjustedBasis(asset, asOfDate)) return originalAccumulatedDepreciation(asset, asOfDate);
        BigDecimal prior = asset.getAccumulatedDepreciationAtOverride() == null
                ? originalAccumulatedDepreciation(asset, asset.getCurrentValueEffectiveDate())
                : asset.getAccumulatedDepreciationAtOverride();
        return prior.add(adjustedDepreciation(asset, asOfDate)).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal originalAccumulatedDepreciation(Asset asset, LocalDate asOfDate) {
        if (asset.getDepreciationStartDate() == null) return BigDecimal.ZERO;
        LocalDate today = asOfDate == null ? LocalDate.now() : asOfDate;
        LocalDate start = asset.getDepreciationStartDate().withDayOfMonth(1);
        if (start.isAfter(today)) return BigDecimal.ZERO;
        LocalDate currentMonth = today.withDayOfMonth(1);
        int elapsedMonths = (int) Period.between(start, currentMonth).toTotalMonths() + 1;
        int depreciatedMonths = Math.min(elapsedMonths, asset.getUsefulLifeMonths());
        BigDecimal depreciableAmount = asset.getCost().subtract(asset.getSalvageValue());
        return depreciableAmount
                .multiply(BigDecimal.valueOf(depreciatedMonths))
                .divide(BigDecimal.valueOf(asset.getUsefulLifeMonths()), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal adjustedCarryingValue(Asset asset, LocalDate asOfDate) {
        BigDecimal value = asset.getCurrentValueOverride().subtract(adjustedDepreciation(asset, asOfDate));
        BigDecimal floor = asset.getSalvageValue().min(asset.getCurrentValueOverride());
        return value.max(floor).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal adjustedDepreciation(Asset asset, LocalDate asOfDate) {
        LocalDate effectiveMonth = asset.getCurrentValueEffectiveDate().withDayOfMonth(1);
        LocalDate currentMonth = asOfDate.withDayOfMonth(1);
        int elapsedMonths = Math.max(0, (int) Period.between(effectiveMonth, currentMonth).toTotalMonths());
        int originalElapsed = Math.max(0, (int) Period.between(
                asset.getDepreciationStartDate().withDayOfMonth(1), effectiveMonth).toTotalMonths());
        int remainingMonths = Math.max(1, asset.getUsefulLifeMonths() - originalElapsed);
        int depreciatedMonths = Math.min(elapsedMonths, remainingMonths);
        BigDecimal residual = asset.getSalvageValue().min(asset.getCurrentValueOverride());
        return asset.getCurrentValueOverride().subtract(residual)
                .multiply(BigDecimal.valueOf(depreciatedMonths))
                .divide(BigDecimal.valueOf(remainingMonths), 2, RoundingMode.HALF_UP);
    }

    private static boolean usesAdjustedBasis(Asset asset, LocalDate asOfDate) {
        return asset.getCurrentValueOverride() != null
                && asset.getCurrentValueEffectiveDate() != null
                && !asOfDate.isBefore(asset.getCurrentValueEffectiveDate());
    }

    private static LocalDate valuationDate(Asset asset) {
        return asset.getDisposedAt() == null ? LocalDate.now() : asset.getDisposedAt();
    }
}
