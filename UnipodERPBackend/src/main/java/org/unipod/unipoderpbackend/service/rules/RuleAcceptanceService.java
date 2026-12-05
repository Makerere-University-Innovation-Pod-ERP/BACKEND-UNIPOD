package org.unipod.unipoderpbackend.service.rules;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.model.rules.DepartmentRule;
import org.unipod.unipoderpbackend.model.rules.RuleScope;
import org.unipod.unipoderpbackend.repository.rules.DepartmentRuleRepository;

@Service
public class RuleAcceptanceService {
    private final DepartmentRuleRepository rules;
    private final JdbcTemplate jdbcTemplate;

    public RuleAcceptanceService(DepartmentRuleRepository rules, JdbcTemplate jdbcTemplate) {
        this.rules = rules;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireCurrentAcceptance(UUID sectorId, String acceptedRulesVersion) {
        // Keep rule publication/edits from changing the required set between validation and registration commit.
        jdbcTemplate.execute("LOCK TABLE department_rules IN SHARE MODE");
        String current = rules.findAllByPublishedTrueAndMustAcceptTrue().stream()
                .filter(rule -> rule.getScope() == RuleScope.GENERAL
                        || rule.getScope() == RuleScope.SECTOR && sectorId.equals(rule.getScopeId()))
                .sorted((first, second) -> first.getId().toString().compareTo(second.getId().toString()))
                .map(RuleAcceptanceService::versionEntry)
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        if ("[]".equals(current)) {
            return;
        }
        String expected = fingerprint(current);
        if (acceptedRulesVersion == null || !expected.equalsIgnoreCase(acceptedRulesVersion)) {
            throw new TrainingConflictException(
                    "Accept the current published department rules before registering.");
        }
    }

    private static String versionEntry(DepartmentRule rule) {
        return "[\"" + rule.getId() + "\"," + rule.getRuleVersion() + "]";
    }

    private static String fingerprint(String json) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required to validate accepted rules.", exception);
        }
    }
}
