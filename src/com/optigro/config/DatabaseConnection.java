package com.optigro.config;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Shared MySQL 8 JDBC connection factory with optional environment overrides.
 */
public class DatabaseConnection {
    private static final String URL = System.getenv("OPTIGRO_DB_URL") != null
            ? System.getenv("OPTIGRO_DB_URL")
            : "jdbc:mysql://localhost:3306/optigro?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    private static final String USER = System.getenv("OPTIGRO_DB_USER") != null
            ? System.getenv("OPTIGRO_DB_USER")
            : "root";
    private static final String PASSWORD = System.getenv("OPTIGRO_DB_PASS") != null
            ? System.getenv("OPTIGRO_DB_PASS")
            : "dbms";

    private DatabaseConnection() {}

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }

    public static boolean isAvailable() {
        try (Connection conn = getConnection()) {
            return conn != null && !conn.isClosed();
        } catch (SQLException e) {
            return false;
        }
    }
}
