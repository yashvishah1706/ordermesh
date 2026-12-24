package com.ordermesh.store;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/** Calls the Spring order service. */
@ApplicationScoped
public class OrderClient {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .version(HttpClient.Version.HTTP_1_1).build();
    private final ObjectMapper json;
    private final String base;

    public OrderClient(ObjectMapper json, @ConfigProperty(name = "orders.url") String base) {
        this.json = json;
        this.base = base;
    }

    /** Returns the order id, or empty if the order service could not take it right now. */
    public Optional<String> create(String requestKey, String customerId, String productId, int quantity, BigDecimal amount) {
        try {
            String body = json.writeValueAsString(Map.of("requestKey", requestKey, "customerId", customerId,
                    "productId", productId, "quantity", quantity, "totalAmount", amount));
            var res = send(HttpRequest.newBuilder(URI.create(base + "/api/orders"))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)));
            if (res.statusCode() / 100 != 2) return Optional.empty();
            return Optional.of(json.readTree(res.body()).get("id").asText());
        } catch (java.io.IOException e) {
            return Optional.empty();
        }
    }

    public Optional<String> status(String orderId) {
        try {
            var res = send(HttpRequest.newBuilder(URI.create(base + "/api/orders/" + orderId)));
            if (res.statusCode() != 200) return Optional.empty();
            return Optional.of(json.readTree(res.body()).get("status").asText());
        } catch (java.io.IOException e) {
            return Optional.empty();
        }
    }

    private HttpResponse<String> send(HttpRequest.Builder b) throws java.io.IOException {
        try {
            return http.send(b.timeout(Duration.ofSeconds(3)).build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.IOException(e);
        }
    }
}
