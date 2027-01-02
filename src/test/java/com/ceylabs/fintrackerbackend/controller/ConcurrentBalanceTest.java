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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Changes made at the same time must all count towards the account balances. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConcurrentBalanceTest {

    private static final int CHANGES = 24;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    private String token = "";
    private long cash;
    private long savings;

    @BeforeEach
    void setUp() throws Exception {
        token = send(HttpMethod.POST, "/api/auth/register", """
                {"name":"Test","email":"%s@example.com","password":"Passw0rd!x","dateOfBirth":"1990-01-01"}"""
                .formatted(UUID.randomUUID())).body().get("accessToken").asString();
        cash = createAccount("Cash");
        savings = createAccount("Savings");
    }

    @Test
    void createdRecordsAllCount() throws Exception {
        assertEquals(Collections.nCopies(CHANGES, 201), atTheSameTime(CHANGES, i -> createExpense()));

        assertEquals(1000 - CHANGES, balance(cash));
    }

    @Test
    void transfersInBothDirectionsAllCount() throws Exception {
        // Two in one direction for each one back. Opposite directions are what could cause a deadlock.
        assertEquals(Collections.nCopies(CHANGES, 201),
                atTheSameTime(CHANGES, i -> i % 3 == 0 ? transfer(savings, cash) : transfer(cash, savings)));

        assertEquals(1000 - CHANGES / 3, balance(cash));
        assertEquals(1000 + CHANGES / 3, balance(savings));
    }

    @Test
    void differentKindsOfChangesAllCount() throws Exception {
        List<Long> records = new ArrayList<>();
        for (int i = 0; i < CHANGES; i++) {
            records.add(createExpense().body().get("id").asLong());
        }
        long template = send(HttpMethod.POST, "/api/templates", """
                {"name":"Lunch","amount":1,"recordType":"EXPENSE","accountId":%d}""".formatted(cash)).body().get("id").asLong();

        List<Integer> statuses = atTheSameTime(CHANGES, i -> switch (i % 4) {
            case 0 -> send(HttpMethod.DELETE, "/api/records/" + records.get(i), ""); // +1
            case 1 -> send(HttpMethod.PUT, "/api/records/" + records.get(i), "{\"amount\":3}"); // -2
            case 2 -> send(HttpMethod.POST, "/api/templates/" + template + "/use", ""); // -1
            default -> send(HttpMethod.PUT, "/api/accounts/" + cash, "{\"name\":\"Cash " + i + "\"}");
        });

        assertEquals(List.of(), statuses.stream().filter(status -> status >= 300).toList());
        assertEquals(1000 - CHANGES - 2 * (CHANGES / 4), balance(cash));
    }

    @Test
    void deletingARecordTwiceRefundsItOnce() throws Exception {
        long record = createExpense().body().get("id").asLong();

        List<Integer> statuses = atTheSameTime(8, i -> send(HttpMethod.DELETE, "/api/records/" + record, ""));

        assertEquals(1, Collections.frequency(statuses, 204), statuses.toString());
        assertEquals(7, Collections.frequency(statuses, 404), statuses.toString());
        assertEquals(1000, balance(cash));
    }

    private interface Change {
        Response make(int number) throws Exception;
    }

    private record Response(int status, JsonNode body) {
    }

    /** Returns the HTTP status of each change. */
    private List<Integer> atTheSameTime(int count, Change change) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int number = i;
                Callable<Integer> task = () -> {
                    start.await();
                    return change.make(number).status();
                };
                results.add(threads.submit(task));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            return statuses;
        }
    }

    private long createAccount(String name) throws Exception {
        return send(HttpMethod.POST, "/api/accounts", """
                {"name":"%s","initialAmount":1000,"currency":"USD","accountType":"GENERAL","color":"#112233"}"""
                .formatted(name)).body().get("id").asLong();
    }

    private Response createExpense() throws Exception {
        return send(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"amount":1,"recordType":"EXPENSE","recordDate":"2026-01-15"}""".formatted(cash));
    }

    private Response transfer(long from, long to) throws Exception {
        return send(HttpMethod.POST, "/api/records", """
                {"accountId":%d,"toAccountId":%d,"amount":1,"recordType":"TRANSFER","recordDate":"2026-01-15"}"""
                .formatted(from, to));
    }

    private double balance(long account) throws Exception {
        return send(HttpMethod.GET, "/api/accounts/" + account, "").body().get("balance").asDouble();
    }

    /** A request that fails with an exception counts as status 500, as it would on a real server. */
    private Response send(HttpMethod method, String path, String json) throws Exception {
        var builder = request(method, path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (!token.isEmpty()) {
            builder.header("Authorization", "Bearer " + token);
        }
        try {
            var response = mockMvc.perform(builder).andReturn().getResponse();
            return new Response(response.getStatus(), objectMapper.readTree(response.getContentAsString()));
        } catch (jakarta.servlet.ServletException e) {
            return new Response(500, null);
        }
    }
}
