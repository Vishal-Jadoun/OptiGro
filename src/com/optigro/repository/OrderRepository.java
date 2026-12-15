package com.optigro.repository;

import com.optigro.config.DatabaseConnection;
import com.optigro.constants.OrderStatus;
import com.optigro.models.Order;

import java.io.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public class OrderRepository implements BaseRepository<Order> {
    private final ConcurrentHashMap<Integer, Order> store = new ConcurrentHashMap<>();
    private final AtomicInteger counter = new AtomicInteger(5000);

    @Override
    public void save(Order order) {
        store.put(order.getOrderId(), order);
    }

    @Override
    public Optional<Order> findById(int id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public List<Order> findAll() {
        return new ArrayList<>(store.values());
    }

    @Override
    public boolean deleteById(int id) {
        return store.remove(id) != null;
    }

    @Override
    public int nextId() {
        return counter.incrementAndGet();
    }

    public List<Order> findByCustomerId(int customerId) {
        return store.values().stream()
            .filter(o -> o.getCustomerId() == customerId)
            .collect(Collectors.toList());
    }

    
    public synchronized void appendOrderToCsv(Order order, String filePath) throws IOException {
        File file = new File(filePath);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        boolean writeHeader = !file.exists() || file.length() == 0;

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file, true))) {
            if (writeHeader) {
                writer.write("# orderId,customerId,total,paymentMode,status,placedAt\n");
            }
            writer.write(String.format("%d,%d,%.2f,%s,%s,%s%n",
                order.getOrderId(), order.getCustomerId(), order.getTotal(),
                order.getPaymentMode().name(), order.getStatus().name(), order.getPlacedAt()));
        }
    }

    // ==========================================
    // JDBC Persistence (MySQL 8.0)
    // ==========================================
    public void insertOrderToDb(Order order) {
        String sql = "INSERT INTO orders (order_id, customer_id, total, payment_mode, status, placed_at) "
                + "VALUES (?, ?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE status = VALUES(status), total = VALUES(total)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, order.getOrderId());
            ps.setInt(2, order.getCustomerId());
            ps.setDouble(3, order.getTotal());
            ps.setString(4, order.getPaymentMode().name());
            ps.setString(5, order.getStatus().name());
            ps.setTimestamp(6, Timestamp.valueOf(order.getPlacedAt()));
            ps.executeUpdate();
        } catch (SQLException ignored) {
        }
    }

    public void updateStatusInDb(int orderId, OrderStatus status) {
        String sql = "UPDATE orders SET status = ? WHERE order_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status.name());
            ps.setInt(2, orderId);
            ps.executeUpdate();
        } catch (SQLException ignored) {
        }
    }
}
