package org.unipod.unipoderpbackend.controller.media;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MediaContractMilestoneInvoiceTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void milestoneTotalAboveAgreedPriceStillCreatesInvoicesAndLogsWarning() throws Exception {
        String body = """
                {"client":"Client","event_name":"Media event","event_date":"2027-01-15",
                 "agreed_price":1000,"currency":"UGX","generate_invoices":true,
                 "customer_email":"client@example.test",
                 "milestone_payment_dates":[{"label":"M1","amount":600},{"label":"M2","amount":600}]}
                """;

        mockMvc.perform(post("/media/contracts").with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agreedPrice").value(1000))
                .andExpect(jsonPath("$.invoiceIds").isArray());
    }

    @Test
    void milestoneTotalAtOrBelowAgreedPriceCreatesInvoicesNormally() throws Exception {
        String body = """
                {"client":"Client","event_name":"Media event","event_date":"2027-01-15",
                 "agreed_price":1000,"currency":"UGX","generate_invoices":true,
                 "customer_email":"client@example.test",
                 "milestone_payment_dates":[{"label":"M1","amount":400},{"label":"M2","amount":600}]}
                """;

        mockMvc.perform(post("/media/contracts").with(as("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agreedPrice").value(1000))
                .andExpect(jsonPath("$.invoiceIds").isArray());
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return user("milestone-" + UUID.randomUUID() + "@test.local").roles(role);
    }
}