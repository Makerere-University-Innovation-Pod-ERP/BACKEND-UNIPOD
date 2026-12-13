package org.unipod.unipoderpbackend.controller.media;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MediaContractApiAuthorizationIntegrationTest {
    private static final String[] CONTRACT_READ_CREATE_ROLES = {
            "ADMINISTRATOR", "INNOVATION_COORDINATOR", "DEPARTMENT_COORDINATOR",
            "SECTOR_OFFICER", "FINANCE_OFFICER", "MULTIMEDIA_OFFICER"
    };
    private static final String[] CONTRACT_STATUS_ROLES = {
            "ADMINISTRATOR", "INNOVATION_COORDINATOR", "DEPARTMENT_COORDINATOR",
            "SECTOR_OFFICER", "MULTIMEDIA_OFFICER"
    };

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void listCreateAndStatusEnforceTheirDocumentedRoleSets() throws Exception {
        for (String role : CONTRACT_READ_CREATE_ROLES) {
            mockMvc.perform(get("/media/contracts").with(as(role))).andExpect(status().isOk());
            mockMvc.perform(post("/media/contracts").with(as(role))
                            .contentType(MediaType.APPLICATION_JSON).content(contractBody()))
                    .andExpect(status().isCreated());
        }
        for (String role : new String[] {"RECEPTIONIST", "OBSERVER", "SUBMITTER"}) {
            mockMvc.perform(get("/media/contracts").with(as(role))).andExpect(status().isForbidden());
            mockMvc.perform(post("/media/contracts").with(as(role))
                            .contentType(MediaType.APPLICATION_JSON).content(contractBody()))
                    .andExpect(status().isForbidden());
        }

        for (String role : CONTRACT_STATUS_ROLES) {
            UUID contractId = createContract();
            mockMvc.perform(patch("/media/contracts/{id}/status", contractId).with(as(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                    .andExpect(status().isOk());
        }
        UUID financeContract = createContract();
        mockMvc.perform(patch("/media/contracts/{id}/status", financeContract).with(as("FINANCE_OFFICER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isForbidden());
        UUID receptionContract = createContract();
        mockMvc.perform(patch("/media/contracts/{id}/status", receptionContract).with(as("RECEPTIONIST"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void signedDocumentUploadAndDownloadEnforceTheirDocumentedRoleSets() throws Exception {
        for (String role : CONTRACT_STATUS_ROLES) {
            UUID contractId = createContract();
            mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                            .file(signedContractDocument()).with(as(role)))
                    .andExpect(status().isCreated());
        }
        for (String role : new String[] {"FINANCE_OFFICER", "RECEPTIONIST", "OBSERVER", "SUBMITTER"}) {
            UUID contractId = createContract();
            mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                            .file(signedContractDocument()).with(as(role)))
                    .andExpect(status().isForbidden());
        }

        UUID signedContractId = signedContract();
        for (String role : CONTRACT_READ_CREATE_ROLES) {
            MvcResult download = mockMvc.perform(get("/media/contracts/{id}/document/file", signedContractId)
                            .with(as(role)))
                    .andExpect(request().asyncStarted())
                    .andReturn();
            mockMvc.perform(asyncDispatch(download)).andExpect(status().isOk());
        }
        for (String role : new String[] {"RECEPTIONIST", "OBSERVER", "SUBMITTER"}) {
            mockMvc.perform(get("/media/contracts/{id}/document/file", signedContractId).with(as(role)))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void aDraftContractCanBeReadUpdatedAndDeletedButFinanceMayOnlyReadIt() throws Exception {
        UUID id = createContract();

        mockMvc.perform(get("/media/contracts/{id}", id).with(as("FINANCE_OFFICER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.client").value("Client"));

        mockMvc.perform(put("/media/contracts/{id}", id).with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"client":"Updated client","event_name":"Updated event",
                                 "event_date":"2027-02-01","venue":"Main hall","agreed_price":2000,
                                 "currency":"UGX"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.client").value("Updated client"))
                .andExpect(jsonPath("$.eventName").value("Updated event"))
                .andExpect(jsonPath("$.agreedPrice").value(2000));

        mockMvc.perform(put("/media/contracts/{id}", id).with(as("FINANCE_OFFICER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"client":"Updated client","event_name":"Updated event",
                                 "event_date":"2027-02-01","agreed_price":2000,"currency":"UGX"}
                                """))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/media/contracts/{id}", id).with(as("FINANCE_OFFICER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/media/contracts/{id}", id).with(as("ADMINISTRATOR")))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/media/contracts/{id}", id).with(as("ADMINISTRATOR")))
                .andExpect(status().isNotFound());
    }

    private UUID signedContract() throws Exception {
        UUID contractId = createContract();
        mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .file(signedContractDocument()).with(as("ADMINISTRATOR")))
                .andExpect(status().isCreated());
        return contractId;
    }

    private static MockMultipartFile signedContractDocument() {
        return new MockMultipartFile("file", "signed.pdf", MediaType.APPLICATION_PDF_VALUE,
                "%PDF-1.4 signed contract".getBytes(StandardCharsets.UTF_8));
    }

    private UUID createContract() throws Exception {
        MvcResult result = mockMvc.perform(post("/media/contracts").with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(contractBody()))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode response = mapper.readTree(result.getResponse().getContentAsString());
        UUID id = UUID.fromString(response.get("id").asString());
        assertNotNull(id);
        return id;
    }

    private static String contractBody() {
        return """
                {"client":"Client","event_name":"Media event","event_date":"2027-01-15",
                 "agreed_price":1000,"currency":"UGX","generate_invoices":false}
                """;
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return user("contract-" + UUID.randomUUID() + "@test.local").roles(role);
    }
}
