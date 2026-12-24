package com.ordermesh.store;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.panache.common.Sort;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.resteasy.reactive.server.ServerExceptionMapper;
import java.math.BigDecimal;
import java.util.*;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class StoreResource {
    public record CheckoutRequest(String customerId, List<CheckoutService.Item> items) {}
    public record LineView(String productId, int quantity, BigDecimal amount, String orderId, String status) {}
    public record CheckoutView(String id, BigDecimal total, List<LineView> lines) {}

    private final CheckoutService checkouts;
    private final Sender sender;
    private final OrderClient orders;

    public StoreResource(CheckoutService checkouts, Sender sender, OrderClient orders) {
        this.checkouts = checkouts;
        this.sender = sender;
        this.orders = orders;
    }

    @GET @Path("/products")
    public List<Product> products(@QueryParam("q") @DefaultValue("") String q,
                                  @QueryParam("category") @DefaultValue("") String category) {
        String like = "%" + q.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return Product.list("lower(name) like ?1 and (?2 = '' or category = ?2)", Sort.by("name"), like, category);
    }

    @POST @Path("/checkouts") @Consumes(MediaType.APPLICATION_JSON)
    public Response checkout(@HeaderParam("Idempotency-Key") String key, CheckoutRequest req) {
        if (req == null) throw new StoreException(400, "body is required");
        Checkout c = checkouts.reserve(key, req.customerId(), req.items());
        sender.send(c.id);
        return Response.status(201).entity(view(c.id)).build();
    }

    @GET @Path("/checkouts/{id}")
    public CheckoutView view(@PathParam("id") String id) {
        Checkout c = QuarkusTransaction.requiringNew().call(() -> Checkout.findById(id));
        if (c == null) throw new StoreException(404, "unknown checkout");
        return new CheckoutView(c.id, c.total, c.lines.stream().map(l -> new LineView(l.productId, l.quantity, l.amount,
                l.orderId, l.orderId == null ? "WAITING" : orders.status(l.orderId).orElse("UNKNOWN"))).toList());
    }

    @ServerExceptionMapper
    public Response map(StoreException e) {
        return Response.status(e.status).type(MediaType.APPLICATION_JSON).entity(Map.of("error", e.getMessage())).build();
    }
}
