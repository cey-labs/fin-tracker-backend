package com.ceylabs.fintrackerbackend.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Uses real JSON, because a missing field and an explicit null mean different things. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RecordUpdateTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    private String token = "";
    private String recordPath;

    @BeforeEach
    void createRecordPaidByCard() throws Exception {
        token = call(HttpMethod.POST, "/api/auth/register", """
                {"name":"Test","email":"%s@example.com","password":"Passw0rd!x","dateOfBirth":"1990-01-01"}"""
                .formatted(UUID.randomUUID())).get("accessToken").asString();
        long accountId = call(HttpMethod.POST, "/api/accounts", """
                {"name":"Savings","accountType":"GENERAL","initialAmount":1000,"currency":"USD","color":"#112233"}""")
                .get("id").asLong();
        long recordId = call(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"amount":5,"currency":"USD","recordType":"EXPENSE","recordDate":"2026-01-15",
                 "paymentType":"CARD"}""".formatted(accountId)).get("id").asLong();
        recordPath = "/api/records/" + recordId;
    }

    @Test
    void explicitNullClearsThePaymentType() throws Exception {
        call(HttpMethod.PUT, recordPath, "{\"paymentType\":null}");

        assertTrue(savedPaymentType().isNull());
    }

    @Test
    void missingPaymentTypeIsKept() throws Exception {
        call(HttpMethod.PUT, recordPath, "{\"amount\":6}");

        assertEquals("CARD", savedPaymentType().asString());
    }

    @Test
    void paymentTypeCanBeChanged() throws Exception {
        call(HttpMethod.PUT, recordPath, "{\"paymentType\":\"CASH\"}");

        assertEquals("CASH", savedPaymentType().asString());
    }

    private JsonNode savedPaymentType() throws Exception {
        return call(HttpMethod.GET, recordPath, "").get("paymentType");
    }

    private JsonNode call(HttpMethod method, String path, String json) throws Exception {
        var builder = request(method, path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (!token.isEmpty()) {
            builder.header("Authorization", "Bearer " + token);
        }
        return objectMapper.readTree(mockMvc.perform(builder)
                .andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString());
    }
}
