package org.unipod.unipoderpbackend.service.rules;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.model.rules.DepartmentRule;
import org.unipod.unipoderpbackend.model.rules.RuleScope;
import org.unipod.unipoderpbackend.repository.rules.DepartmentRuleRepository;

@ExtendWith(MockitoExtension.class)
class RuleAcceptanceServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T06:00:00Z");
    private static final String RULES_LOCK = "LOCK TABLE department_rules IN SHARE MODE";

    @Mock
    private DepartmentRuleRepository rules;

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Test
    void acceptsUppercaseHexFingerprintsAndLocksTheRuleSetBeforeReadingIt() throws Exception {
        UUID ruleId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        DepartmentRule rule = new DepartmentRule(
                ruleId, "Safety", "Use PPE", RuleScope.GENERAL, null, true, NOW);
        rule.update("Safety", "Use PPE", RuleScope.GENERAL, null, null, true, NOW);
        when(rules.findAllByPublishedTrueAndMustAcceptTrue()).thenReturn(List.of(rule));
        String fingerprint = fingerprint(ruleId, 1);

        new RuleAcceptanceService(rules, jdbcTemplate)
                .requireCurrentAcceptance(UUID.randomUUID(), fingerprint.toUpperCase(Locale.ROOT));

        InOrder calls = inOrder(jdbcTemplate, rules);
        calls.verify(jdbcTemplate).execute(RULES_LOCK);
        calls.verify(rules).findAllByPublishedTrueAndMustAcceptTrue();
    }

    @Test
    void legacyRegistrationWithoutATokenRemainsCompatibleWhenNoRequiredRulesArePublished() {
        when(rules.findAllByPublishedTrueAndMustAcceptTrue()).thenReturn(List.of());

        assertDoesNotThrow(() ->
                new RuleAcceptanceService(rules, jdbcTemplate).requireCurrentAcceptance(UUID.randomUUID(), null));
    }

    @Test
    void rejectsAMissingTokenWhenRequiredRulesExist() {
        UUID ruleId = UUID.randomUUID();
        DepartmentRule rule = new DepartmentRule(
                ruleId, "Safety", "Use PPE", RuleScope.GENERAL, null, true, NOW);
        rule.update("Safety", "Use PPE", RuleScope.GENERAL, null, null, true, NOW);
        when(rules.findAllByPublishedTrueAndMustAcceptTrue()).thenReturn(List.of(rule));

        assertThrows(TrainingConflictException.class, () -> new RuleAcceptanceService(rules, jdbcTemplate)
                .requireCurrentAcceptance(UUID.randomUUID(), null));
    }

    @Test
    void rejectsAStaleFingerprintWhenRequiredRulesExist() throws Exception {
        UUID ruleId = UUID.randomUUID();
        DepartmentRule rule = new DepartmentRule(
                ruleId, "Safety", "Use PPE", RuleScope.GENERAL, null, true, NOW);
        rule.update("Safety", "Use PPE", RuleScope.GENERAL, null, null, true, NOW);
        when(rules.findAllByPublishedTrueAndMustAcceptTrue()).thenReturn(List.of(rule));

        assertThrows(TrainingConflictException.class, () -> new RuleAcceptanceService(rules, jdbcTemplate)
                .requireCurrentAcceptance(UUID.randomUUID(), fingerprint(ruleId, 0)));
    }

    private static String fingerprint(UUID ruleId, int version) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(("[[\"" + ruleId + "\"," + version + "]]").getBytes(StandardCharsets.UTF_8)),
                0,
                16);
    }
}
