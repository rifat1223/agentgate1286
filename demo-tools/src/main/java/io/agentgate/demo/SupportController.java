package io.agentgate.demo;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** REST endpoints that AgentGate imports as tools from /openapi.yaml. */
@RestController
public class SupportController {

    private final SupportData data;
    private final ChaosFilter chaos;

    public SupportController(SupportData data, ChaosFilter chaos) {
        this.data = data;
        this.chaos = chaos;
    }

    @GetMapping("/orders/{orderId}")
    public Map<String, Object> getOrder(@PathVariable String orderId, @RequestParam String customerId) {
        SupportData.Order order = data.order(orderId);
        if (order == null || !order.customerId().equals(customerId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found for this customer");
        }
        SupportData.Customer c = data.customer(order.customerId());
        // The response deliberately carries contact data so the gateway's redaction (FR5) has work to do.
        return Map.of("order", order, "contact", Map.of("email", c.email(), "phone", c.phone(), "nationalId", c.nationalId()));
    }

    @GetMapping("/orders")
    public List<SupportData.Order> listOrders(@RequestParam String customerId) {
        return data.ordersOf(customerId);
    }

    @GetMapping("/customers/{customerId}")
    public SupportData.Customer getCustomer(@PathVariable String customerId) {
        SupportData.Customer c = data.customer(customerId);
        if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "customer not found");
        return c;
    }

    public record RefundRequest(String orderId, String customerId, BigDecimal amount, String currency, String reason) {}

    @PostMapping("/refunds")
    public SupportData.Refund issueRefund(@RequestBody RefundRequest req) {
        SupportData.Order order = data.order(req.orderId());
        if (order == null || !order.customerId().equals(req.customerId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "order does not belong to customer");
        }
        return data.addRefund(req.orderId(), req.customerId(), req.amount(), req.currency(), req.reason());
    }

    public record MessageRequest(String customerId, String channel, String text) {}

    @PostMapping("/messages")
    public SupportData.Message sendMessage(@RequestBody MessageRequest req) {
        if (data.customer(req.customerId()) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "customer not found");
        }
        return data.addMessage(req.customerId(), req.channel(), req.text());
    }

    /** Returns roughly 200 KB so the gateway's size guard (FR5) can be shown. */
    @GetMapping("/reports/export")
    public Map<String, Object> bigReport(@RequestParam(defaultValue = "200") int kb) {
        String row = "order,customer,amount,status;";
        StringBuilder sb = new StringBuilder();
        while (sb.length() < kb * 1024) sb.append(row);
        return Map.of("format", "csv", "content", sb.toString());
    }

    /** Not in openapi.yaml on purpose: the QA5 adoption test adds it from loyalty-openapi.yaml. */
    @GetMapping("/loyalty/{customerId}/points")
    public Map<String, Object> loyaltyPoints(@PathVariable String customerId) {
        if (data.customer(customerId) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "customer not found");
        int points = Math.abs(customerId.hashCode() % 5000);
        return Map.of("customerId", customerId, "points", points, "tier", points > 2500 ? "gold" : "silver");
    }

    @PostMapping("/chaos/down")
    public Map<String, Object> down(@RequestParam(defaultValue = "30") long seconds) {
        chaos.goDown(seconds);
        return Map.of("down", true, "seconds", seconds);
    }

    @PostMapping("/chaos/recover")
    public Map<String, Object> recover() {
        chaos.recover();
        return Map.of("down", false);
    }
}
