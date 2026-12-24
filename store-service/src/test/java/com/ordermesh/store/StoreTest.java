package com.ordermesh.store;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

@QuarkusTest
class StoreTest {
    static final Map<String, String> ORDERS = new ConcurrentHashMap<>(); // requestKey -> order id
    static final Map<String, String> BODIES = new ConcurrentHashMap<>();
    static volatile boolean down;
    static final Map<String, String> STATUS = new ConcurrentHashMap<>(); // order id -> status
    static HttpServer fake;

    @BeforeAll
    static void start() throws Exception {
        ObjectMapper json = new ObjectMapper();
        fake = HttpServer.create(new InetSocketAddress(18081), 0);
        fake.createContext("/api/orders", ex -> {
            String path = ex.getRequestURI().getPath();
            String out = "{\"status\":\"" + STATUS.getOrDefault(path.substring(path.lastIndexOf('/') + 1), "PENDING") + "\"}";
            int code = 200;
            if (down) {
                code = 503;
            } else if (ex.getRequestMethod().equals("POST")) {
                String body = new String(ex.getRequestBody().readAllBytes());
                String key = json.readTree(body).get("requestKey").asText();
                BODIES.put(key, body);
                out = "{\"id\":\"" + ORDERS.computeIfAbsent(key, k -> UUID.randomUUID().toString()) + "\"}";
                code = 201;
            }
            ex.sendResponseHeaders(code, out.getBytes().length);
            ex.getResponseBody().write(out.getBytes());
            ex.close();
        });
        fake.start();
    }

    @AfterAll static void stop() { fake.stop(0); }
    @BeforeEach void up() { down = false; }

    static void product(String id, int stock, String price) {
        QuarkusTransaction.requiringNew().run(() -> {
            Product p = new Product();
            p.id = id; p.name = "Test " + id; p.category = "Test"; p.stock = stock;
            p.price = new java.math.BigDecimal(price);
            p.persist();
        });
    }

    static int stock(String id) {
        return QuarkusTransaction.requiringNew().call(() -> Product.<Product>findById(id).stock);
    }

    static Response buy(String key, String customer, Object... pairs) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) items.add(Map.of("productId", pairs[i], "quantity", pairs[i + 1]));
        var r = given().contentType("application/json").body(Map.of("customerId", customer, "items", items));
        if (key != null) r = r.header("Idempotency-Key", key);
        return r.post("/api/checkouts");
    }

    static List<Response> together(int n, java.util.function.IntFunction<Response> call) throws Exception {
        var pool = Executors.newFixedThreadPool(16);
        List<Future<Response>> f = new ArrayList<>();
        for (int i = 0; i < n; i++) { int k = i; f.add(pool.submit(() -> call.apply(k))); }
        List<Response> out = new ArrayList<>();
        for (var x : f) out.add(x.get());
        pool.shutdown();
        return out;
    }

    @Test void searchAndFilter() {
        given().get("/api/products?q=MOUSE").then().statusCode(200).body("name", contains("Wireless mouse"));
        given().get("/api/products?category=Audio").then().body("category", everyItem(is("Audio"))).body("size()", is(3));
        given().queryParam("q", "%").get("/api/products").then().body("size()", is(0));
    }

    @Test void priceComesFromTheServerAndRepeatedLinesAreAdded() {
        product("t-price", 10, "12.50");
        buy("k-price", "ana", "t-price", 2, "t-price", 1).then().statusCode(201)
                .body("total", is(37.50f)).body("lines.size()", is(1)).body("lines[0].status", is("PENDING"));
        assertEquals(7, stock("t-price"));
        assert BODIES.get("k-price:t-price").contains("37.50");
    }

    @Test void badRequestsChangeNothing() {
        product("t-bad", 5, "1.00");
        buy(null, "ana", "t-bad", 1).then().statusCode(400);
        buy("k-b1", " ", "t-bad", 1).then().statusCode(400);
        buy("k-b2", "ana", "t-bad", 0).then().statusCode(400);
        buy("k-b3", "ana", "t-bad", 21).then().statusCode(400);
        buy("k-b4", "ana").then().statusCode(400);
        buy("k-b5", "ana", "nope", 1).then().statusCode(404);
        assertEquals(5, stock("t-bad"));
    }

    @Test void oneShortItemCancelsTheWholeCart() {
        product("t-a", 5, "1.00");
        product("t-b", 1, "1.00");
        buy("k-short", "ana", "t-a", 2, "t-b", 2).then().statusCode(409).body("error", containsString("Test t-b"));
        assertEquals(5, stock("t-a"));
        given().get("/api/checkouts/k-short").then().statusCode(404);
    }

    @Test void theLastItemsAreNeverSoldTwice() throws Exception {
        product("t-race", 25, "5.00");
        var out = together(100, i -> buy("race-" + i, "c" + i, "t-race", 1));
        assertEquals(25, out.stream().filter(r -> r.statusCode() == 201).count());
        assertEquals(75, out.stream().filter(r -> r.statusCode() == 409).count());
        assertEquals(0, stock("t-race"));
    }

    @Test void theSameKeySentTogetherBuysOnce() throws Exception {
        product("t-same", 50, "5.00");
        var out = together(30, i -> buy("same-key", "ana", "t-same", 3));
        assertEquals(30, out.stream().filter(r -> r.statusCode() == 201).count());
        assertEquals(47, stock("t-same"));
    }

    @Test void aKeyCannotBeReusedForAnotherCart() {
        product("t-reuse", 9, "1.00");
        buy("k-reuse", "ana", "t-reuse", 1).then().statusCode(201);
        buy("k-reuse", "ana", "t-reuse", 2).then().statusCode(422);
        buy("k-reuse", "bob", "t-reuse", 1).then().statusCode(422);
        assertEquals(8, stock("t-reuse"));
    }

    @Test void anOutageIsRetriedUntilTheOrderArrives() throws Exception {
        product("t-down", 9, "1.00");
        down = true;
        buy("k-down", "ana", "t-down", 1).then().statusCode(201).body("lines[0].status", is("WAITING"));
        down = false;
        for (int i = 0; i < 50 && !ORDERS.containsKey("k-down:t-down"); i++) Thread.sleep(200);
        org.junit.jupiter.api.Assertions.assertTrue(ORDERS.containsKey("k-down:t-down"), "the order was never re-sent");
        Thread.sleep(500);
        given().get("/api/checkouts/k-down").then().body("lines[0].orderId", is(ORDERS.get("k-down:t-down")));
    }

    @Test void aFailedPaymentGivesTheStockBackOnce() throws Exception {
        product("t-fail", 9, "1.00");
        String order = buy("k-fail", "ana", "t-fail", 4).then().statusCode(201).extract().path("lines[0].orderId");
        assertEquals(5, stock("t-fail"));
        STATUS.put(order, "PAYMENT_FAILED");
        for (int i = 0; i < 40 && stock("t-fail") != 9; i++) Thread.sleep(250);
        Thread.sleep(4500); // two more rounds of the job must not add it again
        assertEquals(9, stock("t-fail"));
    }

    @Test void aPaidOrderKeepsItsStock() throws Exception {
        product("t-paid", 9, "1.00");
        String order = buy("k-paid", "ana", "t-paid", 4).then().statusCode(201).extract().path("lines[0].orderId");
        STATUS.put(order, "CONFIRMED");
        Thread.sleep(4500);
        assertEquals(5, stock("t-paid"));
    }
}
