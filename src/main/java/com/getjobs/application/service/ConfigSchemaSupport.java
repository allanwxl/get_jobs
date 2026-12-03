package com.getjobs.application.service;

import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

/**
 * SQLite 配置表结构兼容辅助类。
 */
@Slf4j
final class ConfigSchemaSupport {

    private ConfigSchemaSupport() {
    }

    /**
     * 为旧数据库的配置表补充 debugger 列（默认值为 1：开启调试模式）。
     */
    static void ensureDebuggerColumn(DataSource dataSource, String tableName) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            boolean tableExists = false;
            Set<String> columns = new HashSet<>();
            try (ResultSet rs = statement.executeQuery("PRAGMA table_info('" + tableName + "')")) {
                while (rs.next()) {
                    tableExists = true;
                    columns.add(rs.getString("name"));
                }
            }
            if (!tableExists || columns.contains("debugger")) {
                return;
            }
            statement.execute("ALTER TABLE " + tableName + " ADD COLUMN debugger INTEGER NOT NULL DEFAULT 1");
            log.info("已为 {} 表补充 debugger 列（默认开启调试模式）", tableName);
        } catch (Exception e) {
            log.warn("检查或补充 {} 表 debugger 列失败: {}", tableName, e.getMessage());
        }
    }
}
