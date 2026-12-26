package dev.we13ailab.flashsale;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiErrorHandlingTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void missingOrInvalidIdempotencyKeyReturnsProblemDetail() throws Exception {
        String body = "{\"customerId\":\"c1\",\"productId\":1,\"quantity\":1}";
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail", containsString("Idempotency-Key")));

        mvc.perform(post("/api/orders").header("Idempotency-Key", "   ")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail", containsString("Idempotency-Key")));
    }

    @Test
    void malformedJsonAndValidationErrorsReturnProblemDetail() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Malformed request body"));

        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"\",\"name\":\"Missing sku\",\"priceCents\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail", containsString("sku")));
    }

    @Test
    void invalidPathAndUnknownResourcesReturnConsistentErrors() throws Exception {
        mvc.perform(get("/api/products/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail", containsString("id")));

        mvc.perform(get("/api/products/999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Product not found"));

        mvc.perform(get("/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Resource not found"));
    }

    @Test
    void unsupportedMethodAndMediaTypeReturnProblemDetail() throws Exception {
        mvc.perform(get("/api/orders"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));

        mvc.perform(post("/api/products").contentType(MediaType.TEXT_PLAIN).content("sku"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    void orderIdempotencyConflictAndReplayWorkOverHttp() throws Exception {
        String created = mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"http-" + UUID.randomUUID() +
                                "\",\"name\":\"HTTP order\",\"priceCents\":500}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode product = json.readTree(created);
        long productId = product.get("id").asLong();
        mvc.perform(post("/api/inventory/" + productId + "/adjustments")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"delta\":3}"))
                .andExpect(status().isOk());

        String key = "http-key-" + UUID.randomUUID();
        String payload = "{\"customerId\":\"c1\",\"productId\":" + productId + ",\"quantity\":2}";
        String order = mvc.perform(post("/api/orders").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String orderId = json.readTree(order).get("id").asString();

        mvc.perform(post("/api/orders").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));

        mvc.perform(post("/api/orders").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"c1\",\"productId\":" + productId + ",\"quantity\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Idempotency key was used for another order"));
    }
}
