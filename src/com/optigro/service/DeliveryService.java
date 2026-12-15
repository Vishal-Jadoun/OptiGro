package com.optigro.service;

import com.optigro.config.DatabaseConnection;
import com.optigro.constants.PartnerStatus;
import com.optigro.constants.OrderStatus;
import com.optigro.models.Delivery;
import com.optigro.models.DeliveryPartner;
import com.optigro.models.Order;
import com.optigro.repository.DeliveryPartnerRepository;

import java.io.*;
import java.sql.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class DeliveryService {
    private final DeliveryPartnerRepository partnerRepo;
    private final Queue<Integer> availablePartners = new ArrayDeque<>();
    private final Queue<Order> pendingOrders = new ArrayDeque<>();
    private final ConcurrentHashMap<Integer, Delivery> deliveries = new ConcurrentHashMap<>();
    private final AtomicInteger deliveryCounter = new AtomicInteger(7000);
    private final Set<Integer> flaggedLowRatedPartners = new HashSet<>();

    private java.util.function.Function<Integer, Optional<Order>> orderLookup;
    private java.util.function.BiConsumer<Integer, OrderStatus> orderStatusUpdater;

    public DeliveryService(DeliveryPartnerRepository partnerRepo) {
        this.partnerRepo = partnerRepo;
    }

    public void setOrderLookup(java.util.function.Function<Integer, Optional<Order>> orderLookup) {
        this.orderLookup = orderLookup;
    }

    public void setOrderStatusUpdater(java.util.function.BiConsumer<Integer, OrderStatus> orderStatusUpdater) {
        this.orderStatusUpdater = orderStatusUpdater;
    }

    public synchronized void syncCounterFromStorage(String csvPath) {
        int maxId = deliveryCounter.get();
        String sql = "SELECT COALESCE(MAX(delivery_id), 0) FROM deliveries";
        try (Connection conn = DatabaseConnection.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) {
                maxId = Math.max(maxId, rs.getInt(1));
            }
        } catch (SQLException ignored) {
        }

        if (csvPath != null) {
            File file = new File(csvPath);
            if (file.exists()) {
                try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        String[] parts = line.split(",");
                        if (parts.length > 0) {
                            int id = Integer.parseInt(parts[0].trim());
                            if (id > maxId) maxId = id;
                        }
                    }
                } catch (IOException | NumberFormatException ignored) {
                }
            }
        }
        if (maxId > deliveryCounter.get()) {
            deliveryCounter.set(maxId);
        }
    }

    public synchronized void registerPartnerOnline(int partnerId) {
        partnerRepo.findById(partnerId).ifPresent(p -> {
            p.setStatus(PartnerStatus.ONLINE);
            if (!availablePartners.contains(partnerId)) {
                availablePartners.offer(partnerId);
            }
            partnerRepo.updatePartnerInDb(p);
            System.out.printf("[DeliveryHub] Partner %s is now ONLINE (Queue Position: %d)%n",
                p.getName(), availablePartners.size());

            if (!pendingOrders.isEmpty()) {
                Order waiting = pendingOrders.poll();
                System.out.printf("[DeliveryHub] Auto-dispatching pending Order #%d to newly online partner %s%n",
                    waiting.getOrderId(), p.getName());
                dispatch(waiting);
            }
        });
    }

    public synchronized void registerPartnerOffline(int partnerId) {
        partnerRepo.findById(partnerId).ifPresent(p -> {
            p.setStatus(PartnerStatus.OFFLINE);
            availablePartners.remove(partnerId);
            partnerRepo.updatePartnerInDb(p);
            System.out.printf("[DeliveryHub] Partner %s is now OFFLINE.%n", p.getName());
        });
    }

    public synchronized Delivery dispatch(Order order) {
        if (availablePartners.isEmpty()) {
            pendingOrders.offer(order);
            System.out.printf("[DeliveryHub] No delivery partners online! Order #%d queued in pending queue.%n",
                order.getOrderId());
            return null;
        }

        int partnerId = availablePartners.poll();
        DeliveryPartner partner = partnerRepo.findById(partnerId).orElseThrow();
        partner.setStatus(PartnerStatus.ON_DELIVERY);

        int deliveryId = deliveryCounter.incrementAndGet();
        Delivery delivery = new Delivery(deliveryId, order.getOrderId(), partnerId);
        deliveries.put(deliveryId, delivery);
        insertOrUpdateDeliveryInDb(delivery);
        partnerRepo.updatePartnerInDb(partner);

        if (orderStatusUpdater != null) {
            orderStatusUpdater.accept(order.getOrderId(), OrderStatus.OUT_FOR_DELIVERY);
        }

        System.out.printf("[DeliveryHub] Order #%d dispatched to Partner %s (Delivery #%d)!%n",
            order.getOrderId(), partner.getName(), deliveryId);

        return delivery;
    }

    public synchronized void markDelivered(int deliveryId) {
        Delivery delivery = deliveries.get(deliveryId);
        if (delivery == null) {
            throw new IllegalArgumentException("Delivery record not found: " + deliveryId);
        }
        if (delivery.getDeliveredAt() != null) {
            throw new IllegalStateException("Delivery #" + deliveryId + " has already been delivered.");
        }

        LocalDateTime now = LocalDateTime.now();
        delivery.setDeliveredAt(now);

        long slaMinutes = -1;
        int slaExtraSeconds = 0;
        boolean met = false;
        if (orderLookup != null) {
            Optional<Order> orderOpt = orderLookup.apply(delivery.getOrderId());
            if (orderOpt.isPresent()) {
                Duration totalDuration = Duration.between(orderOpt.get().getPlacedAt(), now);
                slaMinutes = totalDuration.toMinutes();
                slaExtraSeconds = totalDuration.toSecondsPart();
                met = !totalDuration.isNegative() && totalDuration.getSeconds() <= 600;
            }
        }
        delivery.setMetSla(met);

        if (orderStatusUpdater != null) {
            orderStatusUpdater.accept(delivery.getOrderId(), OrderStatus.DELIVERED);
        }

        DeliveryPartner partner = partnerRepo.findById(delivery.getPartnerId()).orElseThrow();
        partner.setStatus(PartnerStatus.ONLINE);
        if (!availablePartners.contains(partner.getPartnerId())) {
            availablePartners.offer(partner.getPartnerId());
        }
        insertOrUpdateDeliveryInDb(delivery);
        partnerRepo.updatePartnerInDb(partner);

        System.out.println("\n╔══════════════════════════════════════════════════════════╗");
        System.out.printf("║ DELIVERED: Order #%-6d fulfilled by %-18s ║%n",
            delivery.getOrderId(), partner.getName());
        if (slaMinutes >= 0) {
            String timeDisplay = (slaMinutes == 10 && !met)
                    ? String.format("10m %02ds", slaExtraSeconds)
                    : String.format("%-2d minutes", slaMinutes);
            System.out.printf("║ Total Fulfillment Time: %-10s                       ║%n", timeDisplay);
            System.out.printf("║ 10-Minute SLA Verdict: [%-28s] ║%n",
                (met ? "MET ✓ (Within 10 Mins)" : "BREACHED ✗ (> 10 Mins)"));
        }
        System.out.println("╚══════════════════════════════════════════════════════════╝");

        try {
            appendDeliveryToCsv(delivery, "data/deliveries.csv");
        } catch (IOException e) {
            System.err.println("[!] Notice: Delivery marked in memory, failed to log to disk: " + e.getMessage());
        }

        if (!pendingOrders.isEmpty()) {
            Order next = pendingOrders.poll();
            dispatch(next);
        }
    }

    public synchronized void appendDeliveryToCsv(Delivery d, String filePath) throws IOException {
        File file = new File(filePath);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        boolean writeHeader = !file.exists() || file.length() == 0;

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file, true))) {
            if (writeHeader) {
                writer.write("# deliveryId,orderId,partnerId,dispatchedAt,deliveredAt,metSla,rating\n");
            }
            writer.write(String.format("%d,%d,%d,%s,%s,%b,%d%n",
                d.getDeliveryId(), d.getOrderId(), d.getPartnerId(),
                d.getDispatchedAt(), d.getDeliveredAt(), d.isMetSla(), d.getRating()));
        }
    }

    public void rateDelivery(int deliveryId, int stars) {
        if (stars < 1 || stars > 5) return;
        Delivery d = deliveries.get(deliveryId);
        if (d != null) {
            d.setRating(stars);
            DeliveryPartner p = partnerRepo.findById(d.getPartnerId()).orElseThrow();
            p.addRating(stars);

            if (p.isLowRated()) {
                flaggedLowRatedPartners.add(p.getPartnerId());
            }
            insertOrUpdateDeliveryInDb(d);
            partnerRepo.updatePartnerInDb(p);
        }
    }

    public void insertOrUpdateDeliveryInDb(Delivery d) {
        String sql = "INSERT INTO deliveries (delivery_id, order_id, partner_id, dispatched_at, delivered_at, met_sla, rating) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE delivered_at = VALUES(delivered_at), "
                + "met_sla = VALUES(met_sla), rating = VALUES(rating)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, d.getDeliveryId());
            ps.setInt(2, d.getOrderId());
            ps.setInt(3, d.getPartnerId());
            ps.setTimestamp(4, Timestamp.valueOf(d.getDispatchedAt()));
            ps.setTimestamp(5, d.getDeliveredAt() != null ? Timestamp.valueOf(d.getDeliveredAt()) : null);
            ps.setBoolean(6, d.isMetSla());
            ps.setInt(7, d.getRating());
            ps.executeUpdate();
        } catch (SQLException ignored) {
        }
    }

    public Optional<Delivery> findActiveDeliveryByPartner(int partnerId) {
        return deliveries.values().stream()
            .filter(d -> d.getPartnerId() == partnerId && d.getDeliveredAt() == null)
            .findFirst();
    }

    public Set<Integer> getFlaggedLowRatedPartners() {
        return Collections.unmodifiableSet(flaggedLowRatedPartners);
    }

    public List<Delivery> getAllDeliveries() {
        return new ArrayList<>(deliveries.values());
    }

    public String generateDeliverySLAReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("===== OPTIGRO 10-MINUTE SLA & DELIVERY REPORT =====\n");
        sb.append(String.format("%-8s %-8s %-16s %-14s %-10s %-8s%n",
            "DelivID", "OrderID", "Partner", "Time (Mins)", "SLA", "Rating"));
        sb.append("-".repeat(70)).append("\n");

        int total = 0;
        int completedCount = 0;
        int metCount = 0;

        for (Delivery d : deliveries.values()) {
            total++;
            if (d.getDeliveredAt() != null) {
                completedCount++;
                if (d.isMetSla()) metCount++;
            }

            String timeStr = "In Transit";
            if (d.getDeliveredAt() != null && orderLookup != null) {
                Optional<Order> orderOpt = orderLookup.apply(d.getOrderId());
                if (orderOpt.isPresent()) {
                    Duration dur = Duration.between(orderOpt.get().getPlacedAt(), d.getDeliveredAt());
                    long mins = dur.toMinutes();
                    timeStr = (mins == 10 && !d.isMetSla())
                            ? String.format("10m %02ds", dur.toSecondsPart())
                            : mins + " mins";
                }
            }

            DeliveryPartner p = partnerRepo.findById(d.getPartnerId()).orElse(null);
            String partnerName = p != null ? p.getName() : "Unknown";

            sb.append(String.format("%-8d %-8d %-16s %-14s %-10s %-8s%n",
                d.getDeliveryId(), d.getOrderId(), partnerName, timeStr,
                d.isMetSla() ? "MET ✓" : (d.getDeliveredAt() == null ? "PENDING" : "BREACH ✗"),
                d.getRating() > 0 ? d.getRating() + "★" : "-"));
        }

        sb.append(String.format("%nTotal Completed Deliveries: %d%n", completedCount));
        if (total > completedCount) {
            sb.append(String.format("In Transit Deliveries: %d%n", total - completedCount));
        }
        if (completedCount > 0) {
            sb.append(String.format("10-Minute SLA Adherence: %d/%d (%.1f%%)%n",
                metCount, completedCount, (metCount * 100.0 / completedCount)));
        }

        if (!flaggedLowRatedPartners.isEmpty()) {
            sb.append("\nFlagged Low-Rated Partners (< 3.0 Stars):\n");
            for (int pid : flaggedLowRatedPartners) {
                partnerRepo.findById(pid).ifPresent(p ->
                    sb.append(String.format(" - Partner #%d: %s (Avg: %.1f stars)%n",
                        pid, p.getName(), p.getAverageRating())));
            }
        }
        return sb.toString();
    }
}
