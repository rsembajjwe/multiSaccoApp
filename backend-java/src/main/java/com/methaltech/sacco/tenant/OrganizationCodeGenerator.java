package com.methaltech.sacco.tenant;

import java.util.Arrays;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class OrganizationCodeGenerator {

    private static final Set<String> IGNORED_WORDS = Set.of(
            "SACCO", "COOPERATIVE", "COOP", "LIMITED", "LTD", "THE", "AND", "OF", "CBO", "GROUP");

    private final TenantRepository tenantRepository;

    public OrganizationCodeGenerator(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    public String nextCode(String organizationName) {
        String base = baseCode(organizationName);
        if (isAvailable(base)) return base;

        for (int index = 0; index < 26 * 26; index++) {
            String candidate = base.substring(0, 2)
                    + (char) ('A' + (index / 26))
                    + (char) ('A' + (index % 26));
            if (isAvailable(candidate)) return candidate;
        }

        throw new IllegalStateException("Could not allocate a unique organization code.");
    }

    public void requireDistinctName(String name, String currentTenantId) {
        // All registration and rename entry points hold this shared row lock through commit.
        tenantRepository.lockById(TenantPurgeService.PLATFORM_TENANT_ID);
        if (nameConflicts(name, currentTenantId)) throw new SaccoNameConflictException();
    }

    boolean nameConflicts(String name, String currentTenantId) {
        return tenantRepository.findAll().stream()
                .filter(tenant -> !TenantPurgeService.PLATFORM_TENANT_ID.equals(tenant.getId()))
                .filter(tenant -> !tenant.getId().equals(currentTenantId))
                .anyMatch(tenant -> resembles(name, tenant.getName()));
    }

    static boolean resembles(String left, String right) {
        String a = nameKey(left);
        String b = nameKey(right);
        if (a.equals(b)) return true;
        if (Math.min(a.length(), b.length()) < 8 || Math.abs(a.length() - b.length()) > 1
                || !a.replaceAll("\\D", "").equals(b.replaceAll("\\D", ""))) return false;
        if (a.length() > b.length()) {
            String temporary = a;
            a = b;
            b = temporary;
        }
        int index = 0;
        while (index < a.length() && a.charAt(index) == b.charAt(index)) index++;
        if (index == a.length()) return true;
        if (a.length() != b.length()) return a.substring(index).equals(b.substring(index + 1));
        if (a.substring(index + 1).equals(b.substring(index + 1))) return true;
        return index + 1 < a.length() && a.charAt(index) == b.charAt(index + 1)
                && a.charAt(index + 1) == b.charAt(index)
                && a.substring(index + 2).equals(b.substring(index + 2));
    }

    private static String nameKey(String name) {
        String words = Normalizer.normalize(name, Normalizer.Form.NFKD).toUpperCase(Locale.ROOT)
                .replaceAll("\\p{M}", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        String key = Arrays.stream(words.split(" "))
                .filter(word -> !IGNORED_WORDS.contains(word) && !"COMMUNITY".equals(word))
                .collect(java.util.stream.Collectors.joining());
        return key.isEmpty() ? words.replace(" ", "") : key;
    }

    String baseCode(String organizationName) {
        String normalized = organizationName == null ? "" : organizationName
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z\\s]", " ")
                .trim();
        String source = Arrays.stream(normalized.split("\\s+"))
                .filter(word -> !word.isBlank())
                .filter(word -> !IGNORED_WORDS.contains(word))
                .reduce("", String::concat);
        return ((source.isBlank() ? "ORGN" : source) + "ORGN").substring(0, 4);
    }

    private boolean isAvailable(String code) {
        return !tenantRepository.existsByAbbreviationIgnoreCase(code);
    }
}
