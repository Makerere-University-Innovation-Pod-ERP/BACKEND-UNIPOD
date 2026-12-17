package org.unipod.unipoderpbackend.controller.media;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = "storage.s3.max-file-size=1048576")
@AutoConfigureMockMvc
@Transactional
class MediaContractDocumentApiIntegrationTest {
    private static final byte[] SIGNED_PDF = "%PDF-1.4 signed media contract".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void uploadingTheSignedContractSignsTheContractAndExposesTheDocument() throws Exception {
        UUID contractId = createContract();

        String response = mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .file(pdf("signed.pdf", SIGNED_PDF))
                        .param("name", "Signed agreement")
                        .with(as("MULTIMEDIA_OFFICER")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contractId").value(contractId.toString()))
                .andExpect(jsonPath("$.name").value("Signed agreement"))
                .andExpect(jsonPath("$.originalFilename").value("signed.pdf"))
                .andExpect(jsonPath("$.contentType").value("application/pdf"))
                .andExpect(jsonPath("$.fileSize").value(SIGNED_PDF.length))
                .andExpect(jsonPath("$.uploadedAt").isNotEmpty())
                .andExpect(jsonPath("$.uploadedBy").isNotEmpty())
                .andExpect(jsonPath("$.downloadUrl")
                        .value("/api/media/contracts/" + contractId + "/document/file"))
                .andReturn().getResponse().getContentAsString();
        UUID documentId = UUID.fromString(mapper.readTree(response).get("id").asString());

        mockMvc.perform(get("/media/contracts/{id}", contractId).with(as("FINANCE_OFFICER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SIGNED"))
                .andExpect(jsonPath("$.signedContractDocId").value(documentId.toString()))
                .andExpect(jsonPath("$.signedBy").isNotEmpty())
                .andExpect(jsonPath("$.signedAt").isNotEmpty())
                .andExpect(jsonPath("$.signedContractDocument.id").value(documentId.toString()))
                .andExpect(jsonPath("$.signedContractDocument.contractId").value(contractId.toString()))
                .andExpect(jsonPath("$.signedContractDocument.name").value("Signed agreement"))
                .andExpect(jsonPath("$.signedContractDocument.originalFilename").value("signed.pdf"))
                .andExpect(jsonPath("$.signedContractDocument.contentType").value("application/pdf"))
                .andExpect(jsonPath("$.signedContractDocument.fileSize").value(SIGNED_PDF.length));

        MvcResult download = mockMvc.perform(get("/media/contracts/{id}/document/file", contractId)
                        .with(as("FINANCE_OFFICER")))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(download))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("signed.pdf")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().contentType(MediaType.APPLICATION_OCTET_STREAM))
                .andExpect(content().bytes(SIGNED_PDF));

        JsonNode listed = mapper.readTree(mockMvc.perform(get("/media/contracts").with(as("ADMINISTRATOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode row = findById(listed, contractId);
        assertNotNull(row);
        assertFalse(row.has("signedContractDocument"));
    }

    @Test
    void markingAContractSignedWithoutADocumentIsRejected() throws Exception {
        UUID contractId = createContract();

        mockMvc.perform(patch("/media/contracts/{id}/status", contractId).with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SIGNED\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "A signed contract document must be uploaded before the contract can be marked as signed."));

        mockMvc.perform(get("/media/contracts/{id}", contractId).with(as("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.signedContractDocId").doesNotExist())
                .andExpect(jsonPath("$.signedBy").doesNotExist())
                .andExpect(jsonPath("$.signedAt").doesNotExist());
    }

    @Test
    void onlyADraftContractCanBeSigned() throws Exception {
        UUID contractId = createContract();
        mockMvc.perform(patch("/media/contracts/{id}/status", contractId).with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .file(pdf("signed.pdf", SIGNED_PDF)).with(as("ADMINISTRATOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_DRAFT"));
    }

    @Test
    void uploadingToAnUnknownContractIsNotFound() throws Exception {
        mockMvc.perform(multipart("/media/contracts/{id}/document", UUID.randomUUID())
                        .file(pdf("signed.pdf", SIGNED_PDF)).with(as("ADMINISTRATOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    void theUploadedFileMustBePresentSupportedAndWithinTheStorageLimit() throws Exception {
        UUID contractId = createContract();

        mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .file(new MockMultipartFile("file", "empty.pdf", MediaType.APPLICATION_PDF_VALUE, new byte[0]))
                        .with(as("ADMINISTRATOR")))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .file(new MockMultipartFile("file", "notes.txt", MediaType.TEXT_PLAIN_VALUE,
                                "not a contract".getBytes(StandardCharsets.UTF_8)))
                        .with(as("ADMINISTRATOR")))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .file(pdf("large.pdf", new byte[1_048_577])).with(as("ADMINISTRATOR")))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .param("name", "Signed agreement").with(as("ADMINISTRATOR")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anUnsignedContractHasNoDownloadableDocument() throws Exception {
        UUID contractId = createContract();

        mockMvc.perform(get("/media/contracts/{id}/document/file", contractId).with(as("ADMINISTRATOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    void aContractCannotBeSignedWithAnotherContractsDocument() throws Exception {
        UUID signedContract = createContract();
        String response = mockMvc.perform(multipart("/media/contracts/{id}/document", signedContract)
                        .file(pdf("signed.pdf", SIGNED_PDF)).with(as("ADMINISTRATOR")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID documentId = UUID.fromString(mapper.readTree(response).get("id").asString());
        UUID draftContract = createContract();

        mockMvc.perform(patch("/media/contracts/{id}/status", draftContract).with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SIGNED\",\"signed_contract_doc_id\":\"" + documentId + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "The signed contract document does not belong to this contract."));
    }

    @Test
    void aContractCannotBeCreatedWithAnotherContractsDocument() throws Exception {
        UUID documentId = uploadSignedDocument();

        mockMvc.perform(post("/media/contracts").with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"client":"Client","event_name":"Media event","event_date":"2027-01-15",
                                 "agreed_price":1000,"currency":"UGX","generate_invoices":false,
                                 "signed_contract_doc_id":"%s"}
                                """.formatted(documentId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "A signed contract document can only be attached by signing a draft contract."));
    }

    @Test
    void aContractCannotBeUpdatedWithAnotherContractsDocument() throws Exception {
        UUID documentId = uploadSignedDocument();
        UUID contractId = createContract();

        mockMvc.perform(put("/media/contracts/{id}", contractId).with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"client":"Client","event_name":"Media event","event_date":"2027-01-15",
                                 "agreed_price":1000,"currency":"UGX",
                                 "signed_contract_doc_id":"%s"}
                                """.formatted(documentId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "The signed contract document does not belong to this contract."));

        mockMvc.perform(get("/media/contracts/{id}", contractId).with(as("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.signedContractDocId").doesNotExist());
    }

    private UUID uploadSignedDocument() throws Exception {
        UUID contractId = createContract();
        String response = mockMvc.perform(multipart("/media/contracts/{id}/document", contractId)
                        .file(pdf("signed.pdf", SIGNED_PDF)).with(as("ADMINISTRATOR")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(mapper.readTree(response).get("id").asString());
    }

    private UUID createContract() throws Exception {
        MvcResult result = mockMvc.perform(post("/media/contracts").with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"client":"Client","event_name":"Media event","event_date":"2027-01-15",
                                 "agreed_price":1000,"currency":"UGX","generate_invoices":false}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(mapper.readTree(result.getResponse().getContentAsString()).get("id").asString());
    }

    private static MockMultipartFile pdf(String name, byte[] content) {
        return new MockMultipartFile("file", name, MediaType.APPLICATION_PDF_VALUE, content);
    }

    private static JsonNode findById(JsonNode contracts, UUID id) {
        for (int index = 0; index < contracts.size(); index++) {
            JsonNode contract = contracts.get(index);
            if (id.toString().equals(contract.get("id").asString())) {
                return contract;
            }
        }
        return null;
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return user("contract-doc-" + UUID.randomUUID() + "@test.local").roles(role);
    }
}
