package com.ceylabs.fintrackerbackend.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RecordPageAndSummaryTest {

    private static final String JANUARY = "startDate=2026-01-01&endDate=2026-01-31";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    private String token;
    private long savings;
    private long cash;
    private long food;
    private long salary;

    @BeforeEach
    void createUserWithAccountsAndCategories() throws Exception {
        register();
        savings = createAccount("Savings");
        cash = createAccount("Cash");
        food = createCategory("Test food", "EXPENSE");
        salary = createCategory("Test salary", "INCOME");
    }

    @Test
    void pagesAreNewestFirstWithoutGapsOrRepeats() throws Exception {
        long oldest = expense(savings, 1, "2026-01-10", "09:00:00");
        long sameTimeA = expense(savings, 2, "2026-01-11", "09:00:00");
        long sameTimeB = expense(savings, 3, "2026-01-11", "09:00:00");
        long later = expense(savings, 4, "2026-01-11", "18:00:00");
        long newest = expense(savings, 5, "2026-01-12", "08:00:00");

        assertEquals(List.of(newest, later), ids(page("size=2&page=0")));
        assertEquals(List.of(sameTimeB, sameTimeA), ids(page("size=2&page=1")));
        JsonNode last = page("size=2&page=2");
        assertEquals(List.of(oldest), ids(last));
        assertEquals(5, last.get("totalItems").asInt());
        assertEquals(3, last.get("totalPages").asInt());
        assertEquals(List.of(), ids(page("size=2&page=3")));
    }

    @Test
    void filtersApplyTogether() throws Exception {
        long match = expense(savings, 1, "2026-01-15", "09:00:00");
        expense(cash, 2, "2026-01-15", "09:00:00");
        expense(savings, 3, "2026-02-15", "09:00:00");
        create(savings, 4, "INCOME", salary, "2026-01-15", "09:00:00");

        String filters = JANUARY + "&accountId=" + savings;
        assertEquals(List.of(match), ids(page(filters + "&categoryId=" + food)));
        assertEquals(List.of(match), ids(page(filters + "&recordType=EXPENSE")));
    }

    @Test
    void oneDateIsEnoughToFilter() throws Exception {
        long january = expense(savings, 1, "2026-01-31", "09:00:00");
        long february = expense(savings, 2, "2026-02-01", "09:00:00");

        assertEquals(List.of(february), ids(page("startDate=2026-02-01")));
        assertEquals(List.of(january), ids(page("endDate=2026-01-31")));
    }

    @Test
    void searchFindsTextInNotesAndPayers() throws Exception {
        long note = described("Weekly SHOPPING trip", null);
        long payer = described(null, "Shopping Centre");
        described("Bus ticket", "Driver");
        described(null, null);

        assertEquals(List.of(payer, note), ids(search("shopping")));
        assertEquals(List.of(note), ids(search("  trip ")));
        assertEquals(List.of(), ids(search("nothing like this")));
        assertEquals(4, search("   ").get("totalItems").asInt(), "A blank search is ignored");
    }

    @Test
    void searchTreatsWildcardsAsText() throws Exception {
        long percent = described("50% off", null);
        long underscore = described("ref_12", null);
        described("500 off, ref 12", null);

        assertEquals(List.of(percent), ids(search("50%")));
        assertEquals(List.of(underscore), ids(search("f_1")));
    }

    @Test
    void searchAppliesTogetherWithOtherFilters() throws Exception {
        long match = described("Lunch", null);
        call(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"amount":5,"recordType":"EXPENSE","recordDate":"2026-01-15","note":"Lunch"}"""
                .formatted(cash));

        JsonNode found = call(HttpMethod.GET, "/api/records/page?search=lunch&accountId=" + savings, "");
        assertEquals(List.of(match), ids(found));
        assertEquals(1, found.get("totalItems").asInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=101"})
    void rejectsInvalidPages(String query) throws Exception {
        mockMvc.perform(get("/api/records/page?" + query).header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void summaryAddsUpTheDateRange() throws Exception {
        expense(savings, 10.10, "2026-01-01", "09:00:00");
        expense(cash, 20.20, "2026-01-31", "09:00:00");
        expense(cash, 5, "2026-01-31", "10:00:00");
        create(savings, 7, "EXPENSE", null, "2026-01-31", "09:00:00");
        create(savings, 500, "INCOME", salary, "2026-01-15", "09:00:00");
        transfer(100, "2026-01-15");
        expense(savings, 999, "2025-12-31", "09:00:00");
        expense(savings, 999, "2026-02-01", "09:00:00");

        JsonNode summary = call(HttpMethod.GET, "/api/records/summary?" + JANUARY, "");

        JsonNode totals = summary.get("totals");
        assertEquals(2, totals.size(), "Transfers have no total");
        assertTotal(totals.get(0), "USD", "EXPENSE", 42.30, 4);
        assertTotal(totals.get(1), "USD", "INCOME", 500, 1);

        JsonNode categories = summary.get("categories");
        assertEquals(2, categories.size(), "Neither the transfer nor the uncategorized expense has a category total");
        assertEquals(salary, categories.get(0).get("categoryId").asLong());
        assertEquals("INCOME", categories.get(0).get("recordType").asString());
        assertEquals("Test food", categories.get(1).get("categoryName").asString());
        assertEquals("#112233", categories.get(1).get("color").asString());
        assertEquals(35.30, categories.get(1).get("total").asDouble());

        JsonNode days = summary.get("dailyExpenses");
        assertEquals(2, days.size());
        assertEquals("2026-01-01", days.get(0).get("date").asString());
        assertEquals(10.10, days.get(0).get("total").asDouble());
        assertEquals("2026-01-31", days.get(1).get("date").asString());
        assertEquals(32.20, days.get(1).get("total").asDouble());
    }

    @Test
    void summaryLeavesOutAccountsExcludedFromStatistics() throws Exception {
        expense(savings, 10, "2026-01-15", "09:00:00");
        expense(cash, 20, "2026-01-16", "09:00:00");
        create(cash, 500, "INCOME", salary, "2026-01-16", "09:00:00");
        call(HttpMethod.PUT, "/api/accounts/" + cash, "{\"excludeFromStatistics\":true}");

        JsonNode summary = call(HttpMethod.GET, "/api/records/summary?" + JANUARY, "");

        assertEquals(1, summary.get("totals").size());
        assertTotal(summary.get("totals").get(0), "USD", "EXPENSE", 10, 1);
        assertEquals(1, summary.get("categories").size());
        assertEquals(10, summary.get("categories").get(0).get("total").asDouble());
        assertEquals(1, summary.get("dailyExpenses").size());
        assertEquals(3, page(JANUARY).get("totalItems").asInt(), "The records themselves are still listed");
    }

    @Test
    void summaryKeepsCurrenciesApart() throws Exception {
        expense(savings, 10, "2026-01-15", "09:00:00");
        call(HttpMethod.PUT, "/api/accounts/" + cash, "{\"currency\":\"LKR\"}");
        expenseIn("LKR", 3000);
        expenseIn("lkr", 500);

        JsonNode summary = call(HttpMethod.GET, "/api/records/summary?" + JANUARY, "");

        assertEquals(2, summary.get("totals").size());
        assertTotal(summary.get("totals").get(0), "LKR", "EXPENSE", 3500, 2);
        assertTotal(summary.get("totals").get(1), "USD", "EXPENSE", 10, 1);
        for (String part : List.of("categories", "dailyExpenses")) {
            JsonNode perCurrency = summary.get(part);
            assertEquals(2, perCurrency.size(), part);
            perCurrency.forEach(total -> assertEquals(
                    total.get("currency").asString().equals("LKR") ? 3500 : 10, total.get("total").asDouble(), part));
        }
    }

    @Test
    void accountCurrenciesAreSavedInUppercase() throws Exception {
        call(HttpMethod.PUT, "/api/accounts/" + cash, "{\"currency\":\"lkr\"}");

        assertEquals("LKR", call(HttpMethod.GET, "/api/accounts/" + cash, "").get("currency").asString());
    }

    @Test
    void summaryWithoutRecordsIsEmpty() throws Exception {
        JsonNode summary = call(HttpMethod.GET, "/api/records/summary?" + JANUARY, "");

        assertEquals(0, summary.get("totals").size());
        assertEquals(0, summary.get("categories").size());
        assertEquals(0, summary.get("dailyExpenses").size());
    }

    @Test
    void otherUsersRecordsAreNeverIncluded() throws Exception {
        expense(savings, 10, "2026-01-15", "09:00:00");
        register();

        assertEquals(List.of(), ids(page("accountId=" + savings)));
        assertEquals(0, call(HttpMethod.GET, "/api/records/summary?" + JANUARY, "").get("totals").size());
    }

    private void register() throws Exception {
        token = null;
        token = call(HttpMethod.POST, "/api/auth/register", """
                {"name":"Test","email":"%s@example.com","password":"Passw0rd!x","dateOfBirth":"1990-01-01"}"""
                .formatted(UUID.randomUUID())).get("accessToken").asString();
    }

    private long createAccount(String name) throws Exception {
        return call(HttpMethod.POST, "/api/accounts", """
                {"name":"%s","accountType":"GENERAL","initialAmount":1000,"currency":"USD","color":"#112233"}"""
                .formatted(name)).get("id").asLong();
    }

    private long createCategory(String name, String type) throws Exception {
        return call(HttpMethod.POST, "/api/categories", """
                {"name":"%s","categoryType":"%s","color":"#112233"}""".formatted(name, type)).get("id").asLong();
    }

    private long expense(long accountId, double amount, String date, String time) throws Exception {
        return create(accountId, amount, "EXPENSE", food, date, time);
    }

    private void expenseIn(String currency, double amount) throws Exception {
        call(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"amount":%s,"currency":"%s","recordType":"EXPENSE","categoryId":%d,"recordDate":"2026-01-15"}"""
                .formatted(cash, amount, currency, food));
    }

    private void assertTotal(JsonNode actual, String currency, String type, double total, int recordCount) {
        assertEquals(currency, actual.get("currency").asString());
        assertEquals(type, actual.get("recordType").asString());
        assertEquals(total, actual.get("total").asDouble());
        assertEquals(recordCount, actual.get("recordCount").asInt());
    }

    private long create(long accountId, double amount, String type, Long categoryId, String date, String time)
            throws Exception {
        return call(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"amount":%s,"currency":"USD","recordType":"%s","categoryId":%s,
                 "recordDate":"%s","recordTime":"%s"}"""
                .formatted(accountId, amount, type, categoryId, date, time)).get("id").asLong();
    }

    private void transfer(double amount, String date) throws Exception {
        call(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"toAccountId":%d,"amount":%s,"currency":"USD","recordType":"TRANSFER","recordDate":"%s"}"""
                .formatted(savings, cash, amount, date));
    }

    private long described(String note, String payer) throws Exception {
        return call(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"amount":5,"recordType":"EXPENSE","recordDate":"2026-01-15","recordTime":"09:00:00",
                 "note":%s,"payer":%s}""".formatted(savings, quoted(note), quoted(payer))).get("id").asLong();
    }

    private String quoted(String text) {
        return text == null ? null : "\"" + text + "\"";
    }

    private JsonNode search(String text) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get("/api/records/page").param("search", text)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode page(String query) throws Exception {
        return call(HttpMethod.GET, "/api/records/page?" + query, "");
    }

    private List<Long> ids(JsonNode page) {
        List<Long> ids = new ArrayList<>();
        page.get("items").forEach(item -> ids.add(item.get("id").asLong()));
        return ids;
    }

    private JsonNode call(HttpMethod method, String path, String json) throws Exception {
        var builder = request(method, path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return objectMapper.readTree(mockMvc.perform(builder)
                .andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString());
    }
}
