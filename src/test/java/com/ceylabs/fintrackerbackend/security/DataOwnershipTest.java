package com.ceylabs.fintrackerbackend.security;

import com.ceylabs.fintrackerbackend.enums.CategoryType;
import com.ceylabs.fintrackerbackend.model.Category;
import com.ceylabs.fintrackerbackend.repository.CategoryRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** One user must never be able to read or change another user's data. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DataOwnershipTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private CategoryRepository categoryRepository;

    private String victim;
    private String attacker;
    private long victimAccount;
    private long victimCategory;
    private long victimLabel;
    private long attackerAccount;
    private long systemCategory;

    @BeforeEach
    void setUp() throws Exception {
        Category system = new Category();
        system.setName("System " + UUID.randomUUID());
        system.setCategoryType(CategoryType.EXPENSE);
        system.setColor("#112233");
        system.setIsSystemDefault(true);
        systemCategory = categoryRepository.save(system).getId();

        victim = register();
        attacker = register();
        victimAccount = createAccount(victim, "Victim account");
        attackerAccount = createAccount(attacker, "Attacker account");
        victimCategory = create(victim, "/api/categories",
                Map.of("name", "Victim category", "categoryType", "EXPENSE", "color", "#112233"));
        victimLabel = create(victim, "/api/labels", Map.of("name", "Victim label", "color", "#112233"));
        create(victim, "/api/records", record(victimAccount, Map.of("categoryId", victimCategory)));
        create(victim, "/api/records", record(victimAccount, Map.of("categoryId", systemCategory)));
    }

    @Test
    void recordFiltersOnlyReturnOwnRecords() throws Exception {
        for (String path : List.of(
                "/api/records?accountId=" + victimAccount,
                "/api/records/account/" + victimAccount,
                "/api/records?categoryId=" + victimCategory,
                "/api/records?categoryId=" + systemCategory)) {
            assertEquals(0, call(GET, path, attacker, null, 200).size(), path);
        }
        assertEquals(2, call(GET, "/api/records?accountId=" + victimAccount, victim, null, 200).size());
        assertEquals(1, call(GET, "/api/records?categoryId=" + systemCategory, victim, null, 200).size());
    }

    @Test
    void updatingRecordCannotTransferIntoAnotherUsersAccount() throws Exception {
        long id = create(attacker, "/api/records", record(attackerAccount, Map.of()));

        call(PUT, "/api/records/" + id, attacker,
                Map.of("recordType", "TRANSFER", "toAccountId", victimAccount, "amount", 500), 400);

        assertEquals(980, balance(victim, victimAccount));
        assertEquals(990, balance(attacker, attackerAccount), "rejected update must not change balances");
    }

    @Test
    void recordCannotBeMovedToAnotherUsersAccount() throws Exception {
        long id = create(attacker, "/api/records", record(attackerAccount, Map.of()));

        call(PUT, "/api/records/" + id, attacker, Map.of("accountId", victimAccount, "recordType", "INCOME"), 400);

        assertEquals(980, balance(victim, victimAccount));
        assertEquals(990, balance(attacker, attackerAccount), "rejected update must not change balances");
    }

    @Test
    void recordsCannotUseAnotherUsersCategoryOrLabel() throws Exception {
        long id = create(attacker, "/api/records", record(attackerAccount, Map.of()));
        for (Map<String, Object> link : foreignLinks()) {
            call(POST, "/api/records", attacker, record(attackerAccount, link), 400);
            call(PUT, "/api/records/" + id, attacker, link, 400);
        }
    }

    @Test
    void templatesCannotUseAnotherUsersData() throws Exception {
        long id = create(attacker, "/api/templates", template(Map.of()));
        for (Map<String, Object> link : foreignLinks()) {
            call(POST, "/api/templates", attacker, template(link), 400);
            call(PUT, "/api/templates/" + id, attacker, template(link), 400);
        }
        call(PUT, "/api/templates/" + id, attacker, template(Map.of("accountId", victimAccount)), 400);
        call(PUT, "/api/templates/" + id, attacker,
                template(Map.of("recordType", "TRANSFER", "toAccountId", victimAccount)), 400);
    }

    @Test
    void ownersCanStillUseAndEditTheirOwnData() throws Exception {
        long savings = createAccount(victim, "Savings");
        Map<String, Object> links = Map.of("categoryId", systemCategory, "labelIds", List.of(victimLabel));

        long recordId = create(victim, "/api/records", record(victimAccount, links));
        call(PUT, "/api/records/" + recordId, victim,
                Map.of("recordType", "TRANSFER", "toAccountId", savings, "amount", 100), 200);
        assertEquals(1100, balance(victim, savings));

        long templateId = create(victim, "/api/templates", template(links));
        call(PUT, "/api/templates/" + templateId, victim, template(Map.of("accountId", victimAccount)), 200);
        call(PUT, "/api/labels/" + victimLabel, victim, Map.of("name", "Renamed", "color", "#445566"), 200);
        call(PUT, "/api/categories/" + victimCategory, victim,
                Map.of("name", "Renamed", "categoryType", "EXPENSE", "color", "#445566"), 200);
    }

    private List<Map<String, Object>> foreignLinks() {
        return List.of(Map.of("categoryId", victimCategory), Map.of("labelIds", List.of(victimLabel)));
    }

    private Map<String, Object> record(long accountId, Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>(Map.of("accountId", accountId, "amount", 10, "currency", "USD",
                "recordType", "EXPENSE", "recordDate", "2026-01-15", "paymentStatus", "CLEARED"));
        body.putAll(extra);
        return body;
    }

    private Map<String, Object> template(Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>(Map.of(
                "name", "Template " + UUID.randomUUID(), "amount", 10, "recordType", "EXPENSE"));
        body.putAll(extra);
        return body;
    }

    private String register() throws Exception {
        return call(POST, "/api/auth/register", null, Map.of("name", "Test", "email", UUID.randomUUID() + "@example.com",
                "password", "Passw0rd!x", "dateOfBirth", "1990-01-01"), 200).get("accessToken").asString();
    }

    private long createAccount(String token, String name) throws Exception {
        return create(token, "/api/accounts", Map.of("name", name, "initialAmount", 1000, "currency", "USD",
                "accountType", "GENERAL", "color", "#112233"));
    }

    private long create(String token, String path, Map<String, Object> body) throws Exception {
        return call(POST, path, token, body, 201).get("id").asLong();
    }

    private double balance(String token, long accountId) throws Exception {
        return call(GET, "/api/accounts/" + accountId, token, null, 200).get("balance").asDouble();
    }

    private JsonNode call(HttpMethod method, String path, String token, Object body, int expectedStatus) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
        }
        var response = mockMvc.perform(builder).andReturn().getResponse();
        assertEquals(expectedStatus, response.getStatus(), method + " " + path + " " + body + " -> " + response.getContentAsString());
        return objectMapper.readTree(response.getContentAsString());
    }
}
