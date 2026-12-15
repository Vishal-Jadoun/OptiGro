package com.optigro.repository;

import com.optigro.config.DatabaseConnection;
import com.optigro.constants.PartnerStatus;
import com.optigro.models.DeliveryPartner;

import java.io.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public class DeliveryPartnerRepository implements BaseRepository<DeliveryPartner> {
    private final ConcurrentHashMap<Integer, DeliveryPartner> store = new ConcurrentHashMap<>();
    private final AtomicInteger counter = new AtomicInteger(6000);

    @Override
    public void save(DeliveryPartner partner) {
        store.put(partner.getPartnerId(), partner);
    }

    @Override
    public Optional<DeliveryPartner> findById(int id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public List<DeliveryPartner> findAll() {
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

    public Optional<DeliveryPartner> findByUserId(int userId) {
        return store.values().stream()
            .filter(p -> p.getUserId() == userId)
            .findFirst();
    }

    public List<DeliveryPartner> findOnline() {
        return store.values().stream()
            .filter(p -> p.getStatus() == PartnerStatus.ONLINE)
            .collect(Collectors.toList());
    }

    public void loadFromCsv(String filePath) throws IOException {
        File file = new File(filePath);
        if (!file.exists()) return;

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;

                String[] parts = line.split(",");
                if (parts.length < 6) continue;

                int id = Integer.parseInt(parts[0].trim());
                int userId = Integer.parseInt(parts[1].trim());
                String name = parts[2].trim();
                PartnerStatus status = PartnerStatus.valueOf(parts[3].trim());
                double rating = Double.parseDouble(parts[4].trim());
                int deliveries = Integer.parseInt(parts[5].trim());

                save(new DeliveryPartner(id, userId, name, status, rating, deliveries));
                if (id >= counter.get()) {
                    counter.set(id);
                }
            }
        }
    }

    // ==========================================
    // JDBC Persistence (MySQL 8.0)
    // ==========================================
    public void loadFromDb() throws SQLException {
        String sql = "SELECT partner_id, user_id, name, status, total_rating, deliveries_done FROM partners";
        try (Connection conn = DatabaseConnection.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                int id = rs.getInt("partner_id");
                save(new DeliveryPartner(id, rs.getInt("user_id"), rs.getString("name"),
                        PartnerStatus.valueOf(rs.getString("status")),
                        rs.getDouble("total_rating"), rs.getInt("deliveries_done")));
                if (id >= counter.get()) {
                    counter.set(id);
                }
            }
        }
    }

    public void updatePartnerInDb(DeliveryPartner p) {
        String sql = "UPDATE partners SET status = ?, total_rating = ?, deliveries_done = ? WHERE partner_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, p.getStatus().name());
            ps.setDouble(2, p.getTotalRating());
            ps.setInt(3, p.getDeliveriesDone());
            ps.setInt(4, p.getPartnerId());
            ps.executeUpdate();
        } catch (SQLException ignored) {
        }
    }
}
