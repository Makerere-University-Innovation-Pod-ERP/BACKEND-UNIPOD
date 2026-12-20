package org.unipod.unipoderpbackend.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.dto.improvement.AcceptRevisionRequest;
import org.unipod.unipoderpbackend.dto.improvement.AcceptRevisionResponse;
import org.unipod.unipoderpbackend.dto.review.StartReviewRoundRequest;
import org.yaml.snakeyaml.Yaml;

/** Keeps the documented revision-accept and review-round contract (openapi.yaml) equal to the code. */
class ReviewAcceptanceOpenApiContractTest {
    private static final Set<String> OPERATOR_ROLES = Set.of("ADMINISTRATOR", "INNOVATION_COORDINATOR");

    private static Map<String, Object> spec;

    @BeforeAll
    static void loadSpec() throws IOException {
        try (Reader reader = Files.newBufferedReader(Path.of("..", "openapi.yaml"), StandardCharsets.UTF_8)) {
            spec = new Yaml().load(reader);
        }
    }

    @Test
    void documentsBothOperationsWithTheirRolesAndResponses() {
        assertOperation("/cases/{id}/revisions/{revisionId}/accept", "post",
                "acceptImprovedCaseVersion", "Case Files",
                Set.of("200", "400", "401", "403", "404", "409", "422"));
        assertOperation("/cases/{id}/review-rounds", "post",
                "startReviewRound", "Reviews",
                Set.of("201", "400", "401", "403", "404", "409", "422"));
    }

    @Test
    void schemasListExactlyTheFieldsTheDtosCarry() {
        assertEquals(components(AcceptRevisionRequest.class), schemaProperties("AcceptRevisionRequest"));
        assertEquals(components(AcceptRevisionResponse.class), schemaProperties("AcceptRevisionResponse"));
        assertEquals(components(StartReviewRoundRequest.class), schemaProperties("StartReviewRoundRequest"));
    }

    @Test
    void requiredFieldsMatchTheRuntimeChecks() {
        assertEquals(Set.of("caseVersion"), schemaRequired("AcceptRevisionRequest"));
        assertEquals(Set.of("briefId", "revisionId", "versionNumber", "briefStage", "acceptedBy", "acceptedAt"),
                schemaRequired("AcceptRevisionResponse"));
        assertEquals(Set.of("mode", "reviewsNeeded", "settingsVersion"),
                schemaRequired("StartReviewRoundRequest"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void reviewsNeededDocumentsTheRangeTheServiceEnforces() {
        Map<String, Object> properties = (Map<String, Object>) schema("StartReviewRoundRequest").get("properties");
        Map<String, Object> reviewsNeeded = (Map<String, Object>) properties.get("reviewsNeeded");
        assertEquals(1, reviewsNeeded.get("minimum"));
        assertEquals(20, reviewsNeeded.get("maximum"));
    }

    private static Set<String> components(Class<?> type) {
        return Arrays.stream(type.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @SuppressWarnings("unchecked")
    private static void assertOperation(
            String path, String method, String operationId, String tag, Set<String> responses) {
        Map<String, Object> paths = (Map<String, Object>) spec.get("paths");
        Map<String, Object> pathItem = (Map<String, Object>) paths.get(path);
        assertNotNull(pathItem, path + " is not documented");
        Map<String, Object> operation = (Map<String, Object>) pathItem.get(method);
        assertNotNull(operation, path + " " + method + " is not documented");
        assertEquals(operationId, operation.get("operationId"), path + " " + method);
        assertEquals(List.of(tag), operation.get("tags"), path + " " + method);
        assertEquals(OPERATOR_ROLES, Set.copyOf((List<String>) operation.get("x-required-roles")), path + " " + method);
        assertEquals(responses, ((Map<String, Object>) operation.get("responses")).keySet(), path + " " + method);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> schema(String name) {
        return (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>) spec.get("components"))
                .get("schemas")).get(name);
    }

    @SuppressWarnings("unchecked")
    private static Set<String> schemaProperties(String name) {
        return new TreeSet<>(((Map<String, Object>) schema(name).get("properties")).keySet());
    }

    @SuppressWarnings("unchecked")
    private static Set<String> schemaRequired(String name) {
        return Set.copyOf((List<String>) schema(name).get("required"));
    }
}
