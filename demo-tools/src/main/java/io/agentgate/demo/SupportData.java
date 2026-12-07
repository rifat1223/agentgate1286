package io.agentgate.demo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Component;

/** Deterministic in-memory data: 50 customers (C1001..C1050), 3 orders each. */
@Component
public class SupportData {

    public record Customer(String customerId, String name, String email, String phone, String nationalId, String tier) {}

    public record Order(String orderId, String customerId, BigDecimal amount, String currency, String status, String item) {}

    public record Refund(String refundId, String orderId, String customerId, BigDecimal amount, String currency, String reason) {}

    public record Message(String messageId, String customerId, String channel, String text) {}

    private final Map<String, Customer> customers = new LinkedHashMap<>();
    private final Map<String, Order> orders = new LinkedHashMap<>();
    private final List<Refund> refunds = new CopyOnWriteArrayList<>();
    private final List<Message> messages = new CopyOnWriteArrayList<>();
    private final Map<String, String> articles = new ConcurrentHashMap<>();
    private final AtomicLong seq = new AtomicLong(9000);

    public SupportData() {
        String[] items = {"Cotton panjabi", "Wireless earbuds", "Rice cooker", "School bag", "Desk lamp", "Smart watch"};
        for (int i = 1; i <= 50; i++) {
            String id = "C" + (1000 + i);
            String phone = String.format("0171%07d", 1000000 + i * 137);
            String nid = String.format("19%015d", 900000000000L + i * 7919L);
            customers.put(id, new Customer(id, "Customer " + i, "customer" + i + "@example.com", phone, nid,
                    i % 5 == 0 ? "gold" : "standard"));
            for (int j = 1; j <= 3; j++) {
                String orderId = "O" + (5000 + (i - 1) * 3 + j);
                BigDecimal amount = BigDecimal.valueOf(250L * j + i * 10L);
                orders.put(orderId, new Order(orderId, id, amount, "BDT", j == 3 ? "SHIPPED" : "DELIVERED",
                        items[(i + j) % items.length]));
            }
        }
        articles.put("KB-1", "How to request a refund: refunds are issued to the original payment method within 7 days.");
        articles.put("KB-2", "Delivery times: Dhaka 1-2 days, outside Dhaka 3-5 days.");
        articles.put("KB-3", "Return policy: unused items can be returned within 14 days with the receipt.");
        articles.put("KB-4", "Warranty: electronics carry a 12-month warranty against manufacturing defects.");
    }

    public Customer customer(String id) { return customers.get(id); }

    public Order order(String id) { return orders.get(id); }

    public List<Order> ordersOf(String customerId) {
        List<Order> out = new ArrayList<>();
        for (Order o : orders.values()) {
            if (o.customerId().equals(customerId)) out.add(o);
        }
        return out;
    }

    public Refund addRefund(String orderId, String customerId, BigDecimal amount, String currency, String reason) {
        Refund r = new Refund("R" + seq.incrementAndGet(), orderId, customerId, amount, currency, reason);
        refunds.add(r);
        return r;
    }

    public Message addMessage(String customerId, String channel, String text) {
        Message m = new Message("M" + seq.incrementAndGet(), customerId, channel, text);
        messages.add(m);
        return m;
    }

    public Map<String, String> articles() { return articles; }
}
