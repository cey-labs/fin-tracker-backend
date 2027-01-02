package com.ceylabs.fintrackerbackend.controller;

import com.ceylabs.fintrackerbackend.model.FinancialRecord;
import com.ceylabs.fintrackerbackend.repository.FinancialRecordRepository;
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
    @Autowired
    private FinancialRecordRepository recordRepository;

    private String token = "";
    private String recordPath;
    private long savings;
    private long cash;
    private long third;

    @BeforeEach
    void createRecordPaidByCard() throws Exception {
        token = call(HttpMethod.POST, "/api/auth/register", """
                {"name":"Test","email":"%s@example.com","password":"Passw0rd!x","dateOfBirth":"1990-01-01"}"""
                .formatted(UUID.randomUUID())).get("accessToken").asString();
        savings = createAccount("Savings");
        cash = createAccount("Cash");
        third = createAccount("Third");
        long recordId = call(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"amount":5,"currency":"USD","recordType":"EXPENSE","recordDate":"2026-01-15",
                 "paymentType":"CARD","payer":"Shop"}""".formatted(savings)).get("id").asLong();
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

    @Test
    void movingAnExpenseMovesItsAmountBetweenAccounts() throws Exception {
        call(HttpMethod.PUT, recordPath, "{\"accountId\":%d,\"amount\":7}".formatted(cash));

        assertEquals(cash, saved("accountId").asLong());
        assertBalances(1000, 993, 1000);

        call(HttpMethod.DELETE, recordPath, "");
        assertBalances(1000, 1000, 1000);
    }

    @Test
    void leavingOutTheAccountKeepsIt() throws Exception {
        call(HttpMethod.PUT, recordPath, "{\"amount\":6}");

        assertEquals(savings, saved("accountId").asLong());
        assertBalances(994, 1000, 1000);
    }

    @Test
    void bothAccountsOfATransferCanChange() throws Exception {
        changeToTransfer(savings, cash);
        assertBalances(995, 1005, 1000);

        call(HttpMethod.PUT, recordPath, "{\"accountId\":%d,\"toAccountId\":%d}".formatted(cash, third));

        assertBalances(1000, 995, 1005);
    }

    @Test
    void aTransferNeedsTwoDifferentAccounts() throws Exception {
        changeToTransfer(savings, cash);

        mockMvc.perform(request(HttpMethod.PUT, recordPath).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":%d}".formatted(cash)))
                .andExpect(status().isBadRequest());

        assertBalances(995, 1005, 1000);
    }

    @Test
    void changingTheTypeClearsFieldsOfTheOldType() throws Exception {
        changeToTransfer(savings, cash);
        assertTrue(saved("payer").isNull());
        assertTrue(saved("paymentType").isNull());

        call(HttpMethod.PUT, recordPath, "{\"recordType\":\"EXPENSE\"}");
        assertTrue(saved("toAccountId").isNull());
        assertBalances(995, 1000, 1000);
    }

    @Test
    void aCategoryMustFitTheRecordType() throws Exception {
        long food = createCategory("Food", "EXPENSE");
        long salary = createCategory("Salary", "INCOME");
        long gifts = createCategory("Gifts", "BOTH");

        assertRejected(HttpMethod.POST, "/api/records", expenseJson(savings, "\"categoryId\":%d,".formatted(salary)));
        assertRejected(HttpMethod.PUT, recordPath, "{\"categoryId\":%d}".formatted(salary));
        assertRejected(HttpMethod.PUT, recordPath, "{\"recordType\":\"INCOME\",\"categoryId\":%d}".formatted(food));
        assertBalances(995, 1000, 1000);

        call(HttpMethod.PUT, recordPath, "{\"categoryId\":%d}".formatted(gifts));
        call(HttpMethod.PUT, recordPath, "{\"recordType\":\"INCOME\"}");
        assertEquals(gifts, saved("categoryId").asLong(), "fits both types");
    }

    private long createCategory(String name, String type) throws Exception {
        return call(HttpMethod.POST, "/api/categories", """
                {"name":"%s","categoryType":"%s","color":"#112233"}""".formatted(name, type)).get("id").asLong();
    }

    @Test
    void recordsGetTheCurrencyOfTheirAccount() throws Exception {
        long rupees = createAccount("Rupees", "LKR");

        JsonNode created = call(HttpMethod.POST, "/api/records", expenseJson(rupees, ""));
        assertEquals("LKR", created.get("currency").asString());

        call(HttpMethod.PUT, recordPath, "{\"accountId\":%d}".formatted(rupees));
        assertEquals("LKR", saved("currency").asString());
    }

    @Test
    void aRecordCannotUseAnotherCurrencyThanItsAccount() throws Exception {
        long rupees = createAccount("Rupees", "LKR");

        assertRejected(HttpMethod.POST, "/api/records", expenseJson(rupees, "\"currency\":\"USD\","));
        assertRejected(HttpMethod.PUT, recordPath, "{\"currency\":\"LKR\"}");
        assertEquals(1000, balance(rupees));
        assertBalances(995, 1000, 1000);
    }

    @Test
    void transfersStayWithinOneCurrency() throws Exception {
        long rupees = createAccount("Rupees", "LKR");

        assertRejected(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"toAccountId":%d,"amount":5,"recordType":"TRANSFER","recordDate":"2026-01-15"}"""
                .formatted(savings, rupees));
        assertRejected(HttpMethod.PUT, recordPath, "{\"recordType\":\"TRANSFER\",\"toAccountId\":%d}".formatted(rupees));
        assertEquals(1000, balance(rupees));
        assertBalances(995, 1000, 1000);
    }

    @Test
    void updatingAnOlderRecordCorrectsItsCurrency() throws Exception {
        FinancialRecord record = recordRepository.findById(Long.valueOf(recordPath.replaceAll(".*/", ""))).orElseThrow();
        record.setCurrency("EUR");
        recordRepository.save(record);

        call(HttpMethod.PUT, recordPath, "{\"amount\":6}");

        assertEquals("USD", saved("currency").asString());
    }

    @Test
    void theCurrencyOfAnAccountIsFixedOnceItHasRecords() throws Exception {
        assertRejected(HttpMethod.PUT, "/api/accounts/" + savings, "{\"currency\":\"LKR\"}");
        call(HttpMethod.PUT, "/api/accounts/" + savings, "{\"currency\":\"USD\",\"name\":\"Renamed\"}");
        call(HttpMethod.PUT, "/api/accounts/" + third, "{\"currency\":\"LKR\"}");

        changeToTransfer(savings, cash);
        assertRejected(HttpMethod.PUT, "/api/accounts/" + cash, "{\"currency\":\"LKR\"}");
    }

    private String expenseJson(long accountId, String currencyField) {
        return """
                {"accountId":%d,"amount":5,%s"recordType":"EXPENSE","recordDate":"2026-01-15"}"""
                .formatted(accountId, currencyField);
    }

    private void assertRejected(HttpMethod method, String path, String json) throws Exception {
        mockMvc.perform(request(method, path).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
    }

    private void changeToTransfer(long from, long to) throws Exception {
        call(HttpMethod.PUT, recordPath,
                "{\"recordType\":\"TRANSFER\",\"accountId\":%d,\"toAccountId\":%d}".formatted(from, to));
    }

    private long createAccount(String name) throws Exception {
        return createAccount(name, "USD");
    }

    private long createAccount(String name, String currency) throws Exception {
        return call(HttpMethod.POST, "/api/accounts", """
                {"name":"%s","accountType":"GENERAL","initialAmount":1000,"currency":"%s","color":"#112233"}"""
                .formatted(name, currency)).get("id").asLong();
    }

    private void assertBalances(double savingsBalance, double cashBalance, double thirdBalance) throws Exception {
        assertEquals(savingsBalance, balance(savings), "Savings");
        assertEquals(cashBalance, balance(cash), "Cash");
        assertEquals(thirdBalance, balance(third), "Third");
    }

    private double balance(long accountId) throws Exception {
        return call(HttpMethod.GET, "/api/accounts/" + accountId, "").get("balance").asDouble();
    }

    private JsonNode saved(String field) throws Exception {
        return call(HttpMethod.GET, recordPath, "").get(field);
    }

    private JsonNode savedPaymentType() throws Exception {
        return saved("paymentType");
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
