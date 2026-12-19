package com.methaltech.sacco.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

class OrganizationCodeGeneratorTest {
    @org.junit.jupiter.api.Test
    void identifiesSmallChangesToTheSameName() {
        org.junit.jupiter.api.Assertions.assertTrue(OrganizationCodeGenerator.resembles("Mutwe Community Group", "mutwe community group"));
        org.junit.jupiter.api.Assertions.assertTrue(OrganizationCodeGenerator.resembles("Mutwe Community Group", "Mutwe SACCO"));
        org.junit.jupiter.api.Assertions.assertTrue(OrganizationCodeGenerator.resembles("Mutwe Community Group", "MUTWE COMMUNITY SACCO"));
        org.junit.jupiter.api.Assertions.assertTrue(OrganizationCodeGenerator.resembles("Hoima Farmers SACCO", "HOIMA-Farmers Ltd."));
        org.junit.jupiter.api.Assertions.assertTrue(OrganizationCodeGenerator.resembles("Mutwe Farmers Group", "Mutew Farmers"));
        org.junit.jupiter.api.Assertions.assertFalse(OrganizationCodeGenerator.resembles("Savings Circle 1", "Savings Circle 2"));
        org.junit.jupiter.api.Assertions.assertFalse(OrganizationCodeGenerator.resembles("Hoima Farmers", "Hoima Teachers"));
    }

    private final TenantRepository tenantRepository = mock(TenantRepository.class);
    private final OrganizationCodeGenerator generator = new OrganizationCodeGenerator(tenantRepository);

    @Test
    void derivesCodeForGroupsCbosAndSaccos() {
        assertThat(generator.baseCode("Green Valley SACCO")).isEqualTo("GREE");
        assertThat(generator.baseCode("Hope Women CBO")).isEqualTo("HOPE");
        assertThat(generator.baseCode("Kampala Traders Group")).isEqualTo("KAMP");
    }

    @Test
    void allocatesAnotherCodeWhenTheDerivedCodeExists() {
        when(tenantRepository.existsByAbbreviationIgnoreCase("GREE")).thenReturn(true);
        when(tenantRepository.existsByAbbreviationIgnoreCase("GRAA")).thenReturn(true);

        assertThat(generator.nextCode("Green Valley SACCO")).isEqualTo("GRAB");
    }
}
