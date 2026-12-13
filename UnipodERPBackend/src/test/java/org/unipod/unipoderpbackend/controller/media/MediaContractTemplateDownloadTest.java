package org.unipod.unipoderpbackend.controller.media;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MediaContractTemplateDownloadTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void templateDownloadReturnsTheStaticFile() throws Exception {
        mockMvc.perform(get("/media/contracts/template").with(as("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(header().exists("Content-Disposition"))
                .andExpect(content().contentType("text/plain"));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return user("template-" + UUID.randomUUID() + "@test.local").roles(role);
    }
}