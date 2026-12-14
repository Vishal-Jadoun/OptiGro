package com.optigro.config;

import com.optigro.repository.*;
import com.optigro.service.BinLayoutService;
import com.optigro.service.OrderService;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;

/**
 * Master system bootstrapper using Hybrid Persistence:
 * loads from MySQL 8.0 via JDBC when available, falling back automatically to data/*.csv.
 */
public class DataInitializer {

    public static void initialize(UserRepository userRepo,
                                  ProductRepository productRepo,
                                  BinLayoutService layout,
                                  CustomerRepository customerRepo,
                                  PickerRepository pickerRepo,
                                  DeliveryPartnerRepository partnerRepo,
                                  OrderService orderService) {

        System.out.println("\n╔══════════════════════════════════════════════════════════╗");
        System.out.println("║         OPTIGRO SYSTEM BOOT & PERSISTENCE INITIALIZER    ║");
        System.out.println("╚══════════════════════════════════════════════════════════╝");

        new File("data").mkdirs();
        new File("reports").mkdirs();

        boolean loadedFromDb = false;
        if (DatabaseConnection.isAvailable()) {
            try {
                userRepo.loadFromDb();
                partnerRepo.loadFromDb();
                productRepo.loadFromDb();
                customerRepo.loadFromDb();
                pickerRepo.loadFromDb();
                if (!userRepo.findAll().isEmpty() && !productRepo.findAll().isEmpty()) {
                    loadedFromDb = true;
                    System.out.println("✓ Persistence Boot Complete! Loaded live data from MySQL 8.0 (JDBC).");
                }
            } catch (SQLException e) {
                System.out.println("[!] MySQL read warning (" + e.getMessage() + "). Falling back to CSV...");
            }
        }

        if (!loadedFromDb) {
            try {
                userRepo.loadFromCsv("data/users.csv");
                partnerRepo.loadFromCsv("data/partners.csv");
                productRepo.loadFromCsv("data/products.csv");
                customerRepo.loadFromCsv("data/customers.csv");
                pickerRepo.loadFromCsv("data/pickers.csv");
                System.out.println("✓ Persistence Boot Complete! Loaded from data/*.csv (Fallback mode).");
            } catch (IOException e) {
                System.out.println("[!] Warning during CSV load: " + e.getMessage() + ". Check file permissions.");
            }
        }

        layout.autoAssignBins();
        System.out.printf("  Users: %-4d | Products: %-4d | Customers: %-4d | Pickers: %-4d | Partners: %-4d%n",
                userRepo.findAll().size(), productRepo.findAll().size(), customerRepo.findAll().size(),
                pickerRepo.findAll().size(), partnerRepo.findAll().size());
    }
}
