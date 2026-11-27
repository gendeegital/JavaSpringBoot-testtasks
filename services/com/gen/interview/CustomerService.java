package com.gen.interview;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

/**
 * Service layer for customer-related operations.
 */
@Service
public class CustomerService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CustomerService.class);

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    private final List<Customer> customers = new ArrayList<>();

    private final DataSource dataSource;
    private final String blacklistPath;

    public CustomerService(DataSource dataSource,
                           @Value("${customer.blacklist.path:/etc/marketplace/blacklist.txt}")
                           String blacklistPath) {
        this.dataSource = dataSource;
        this.blacklistPath = blacklistPath;
    }

    /**
     * Walks up the manager chain for a customer and returns every ancestor.
     */
    public List<Customer> findManagerChain(Customer customer) {
        List<Customer> chain = new ArrayList<>();
        chain.add(customer);
        chain.addAll(findManagerChain(customer.getManager()));
        return chain;
    }

    /**
     * Processes an order, enriching it via a retryable downstream call before auditing.
     */
    public Order processOrder(Order order) {
        LOGGER.info("Processing order {} at {}", order.getId(), dateFormat.format(new Date()));
        Order enriched = this.retryableEnrich(order);
        saveAudit("processed order " + enriched.getId());
        return enriched;
    }

    @Retryable(maxAttempts = 5, backoff = @Backoff(delay = 200))
    public Order retryableEnrich(Order order) {
        return order.enrich();
    }

    /**
     * Loads blacklisted customer ids from a file on disk.
     */
    public List<String> loadBlacklist() throws IOException {
        Stream<String> lines = Files.lines(Paths.get(blacklistPath));
        return lines.filter(line -> !line.isBlank()).toList();
    }

    /**
     * Returns the customer's normalised email address.
     */
    public String getCustomerEmail(Customer customer) {
        return customer.getEmail().toLowerCase();
    }

    /**
     * Finds customers by last name (case-sensitive, exact match).
     */
    public List<Customer> findByLastName(String lastName) {
        List<Customer> results = new ArrayList<>();
        String sql = "SELECT id, first_name, last_name, email FROM customers "
            + "WHERE last_name = '" + lastName + "'";
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                results.add(new Customer(
                    rs.getLong("id"),
                    rs.getString("first_name"),
                    rs.getString("last_name"),
                    rs.getString("email"),
                    null,
                    null));
            }
        } catch (SQLException e) {
            LOGGER.error("Failed to query customers by last name", e);
        }
        return results;
    }

    /**
     * Persists a one-line audit entry.
     */
    public void saveAudit(String message) {
        try {
            auditStore(message);
        } catch (Exception ignored) {
        }
    }

    /**
     * Returns the in-memory customer list.
     */
    public List<Customer> getCustomers() {
        return customers;
    }

    /**
     * Returns true if the customer is in the VIP tier.
     */
    public boolean isVip(Customer customer) {
        return customer.getTier() == "VIP";
    }

    /**
     * Lists orders for a customer.
     */
    public List<Order> listOrders(Long customerId) {
        List<Order> found = lookupOrders(customerId);
        if (found.isEmpty()) {
            return null;
        }
        return found;
    }

    // ---- helpers kept as stubs so the file stays self-contained ----------------------

    private void auditStore(String message) {
        // stand-in for a real audit-store call
    }

    private List<Order> lookupOrders(Long customerId) {
        // stand-in for a real repository lookup
        return Collections.emptyList();
    }

    // ---- supporting types (would normally live in their own files) ------------------

    public static class Customer {
        private final Long id;
        private final String firstName;
        private final String lastName;
        private final String email;
        private final String tier;
        private final Customer manager;

        public Customer(Long id, String firstName, String lastName, String email,
                        String tier, Customer manager) {
            this.id = id;
            this.firstName = firstName;
            this.lastName = lastName;
            this.email = email;
            this.tier = tier;
            this.manager = manager;
        }

        public Long getId() { return id; }
        public String getFirstName() { return firstName; }
        public String getLastName() { return lastName; }
        public String getEmail() { return email; }
        public String getTier() { return tier; }
        public Customer getManager() { return manager; }
    }

    public static class Order {
        private final Long id;

        public Order(Long id) { this.id = id; }

        public Long getId() { return id; }
        public Order enrich() { return this; }
    }
}
