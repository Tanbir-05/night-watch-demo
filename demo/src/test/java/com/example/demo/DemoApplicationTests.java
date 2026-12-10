package com.example.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DemoApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void healthEndpointReturnsOk() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void replayNightZeroIfPresent() throws Exception {
        ClassPathResource resource = new ClassPathResource("Night_Watch_Night_0.json");
        if (!resource.exists()) {
            return;
        }

        JsonNode night0 = objectMapper.readTree(resource.getInputStream());
        Map<Integer, JsonNode> deliveriesBySeq = new LinkedHashMap<>();
        List<JsonNode> deliveries = new ArrayList<>();
        for (JsonNode d : night0.get("deliveries")) {
            deliveries.add(d);
            deliveriesBySeq.put(d.get("event").get("seq").asInt(), d);
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);
        int i = 0;
        while (i < deliveries.size()) {
            JsonNode d = deliveries.get(i);
            String wave = d.has("wave") ? d.get("wave").asText() : "seq";
            if ("ooo".equals(wave) && d.has("block")) {
                int blockIdx = d.get("block").asInt();
                List<JsonNode> blockItems = new ArrayList<>();
                while (i < deliveries.size()
                        && "ooo".equals(deliveries.get(i).path("wave").asText())
                        && deliveries.get(i).path("block").asInt(-1) == blockIdx) {
                    blockItems.add(deliveries.get(i));
                    i++;
                }

                JsonNode waveMeta = night0.get("waves").get(blockIdx);
                List<Future<Void>> futures = new ArrayList<>();
                for (JsonNode seqNode : waveMeta.get("order")) {
                    int targetSeq = seqNode.asInt();
                    JsonNode targetDelivery = deliveriesBySeq.get(targetSeq);
                    futures.add(pool.submit(() -> {
                        sendAndAssert(targetDelivery);
                        return null;
                    }));
                    Thread.sleep(25);
                }
                for (Future<Void> f : futures) {
                    f.get(5, TimeUnit.SECONDS);
                }
            } else {
                sendAndAssert(d);
                i++;
            }
        }
        pool.shutdown();
    }

    private void sendAndAssert(JsonNode delivery) throws Exception {
        String eventJson = objectMapper.writeValueAsString(delivery.get("event"));
        int expectedStatus = delivery.get("status").asInt();
        JsonNode expectedBody = delivery.get("body");

        MvcResult result = mockMvc.perform(post("/decide")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventJson))
                .andExpect(status().is(expectedStatus))
                .andReturn();

        JsonNode actualBody = objectMapper.readTree(result.getResponse().getContentAsString());
        assertEquals(expectedBody.get("decision"), actualBody.get("decision"));
        assertEquals(expectedBody.get("reason_codes"), actualBody.get("reason_codes"));
        assertEquals(expectedBody.get("matched_rules"), actualBody.get("matched_rules"));
        assertEquals(expectedBody.get("actions"), actualBody.get("actions"));
        if (expectedBody.has("balance_after")) {
            assertEquals(expectedBody.get("balance_after"), actualBody.get("balance_after"));
        }
        if (expectedBody.has("facts")) {
            assertEquals(expectedBody.get("facts"), actualBody.get("facts"));
        }
    }
}