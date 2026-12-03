package com.getjobs.application.service;

import com.getjobs.application.controller.BossAnalyticsController;
import com.getjobs.application.entity.BlacklistEntity;
import com.getjobs.application.entity.BossJobDataEntity;
import com.getjobs.application.mapper.BlacklistMapper;
import com.getjobs.application.mapper.BossJobDataMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BossAgencyMarkTest {
    @TempDir
    Path directory;

    @Test
    void migratesLegacyBossDataAndPreservesIsAgencyDuringColumnOrderMigration() throws Exception {
        SQLiteDataSource source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + directory.resolve("boss_agency.db"));
        BossService service = new BossService(null, null, null, null, null, source);

        try (var conn = source.getConnection(); var stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE boss_data (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "company_name TEXT, " +
                    "job_name TEXT, " +
                    "encrypt_id TEXT, " +
                    "encrypt_user_id TEXT, " +
                    "salary TEXT, location TEXT, experience TEXT, degree TEXT, " +
                    "hr_name TEXT, hr_position TEXT, hr_active_status TEXT, delivery_status TEXT, " +
                    "job_description TEXT, job_url TEXT, recruitment_status TEXT, " +
                    "company_address TEXT, industry TEXT, introduce TEXT, financing_stage TEXT, " +
                    "company_scale TEXT, created_at TEXT, updated_at TEXT" +
                    ")");
            stmt.execute("INSERT INTO boss_data (company_name, job_name, encrypt_id, encrypt_user_id) " +
                    "VALUES ('测试外包公司', 'Java工程师', 'e1', 'u1')");

            service.ensureBossDataAgencyColumn();
            try (var rs = stmt.executeQuery("SELECT is_agency FROM boss_data WHERE encrypt_id = 'e1'")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }

            stmt.execute("UPDATE boss_data SET is_agency = 1 WHERE encrypt_id = 'e1'");
            service.ensureBossDataColumnOrder();

            try (var cols = stmt.executeQuery("PRAGMA table_info('boss_data')")) {
                assertTrue(cols.next());
                assertEquals("id", cols.getString("name"));
                assertTrue(cols.next());
                assertEquals("encrypt_id", cols.getString("name"));
                assertTrue(cols.next());
                assertEquals("encrypt_user_id", cols.getString("name"));
            }
            try (var rs = stmt.executeQuery("SELECT company_name, is_agency FROM boss_data WHERE encrypt_id = 'e1'")) {
                assertTrue(rs.next());
                assertEquals("测试外包公司", rs.getString(1));
                assertEquals(1, rs.getInt(2));
            }
        }
    }

    @Test
    void markAndUnmarkAgencySyncsBlacklistAndReturnsExpectedStatus() {
        BlacklistMapper blacklistMapper = mock(BlacklistMapper.class);
        BossJobDataMapper jobMapper = mock(BossJobDataMapper.class);
        BossService service = new BossService(null, null, null, blacklistMapper, jobMapper, null);

        BossJobDataEntity existing = new BossJobDataEntity();
        existing.setId(42L);
        existing.setCompanyName("某某人力咨询");

        when(jobMapper.selectById(42L)).thenReturn(existing);
        when(jobMapper.selectById(999L)).thenReturn(null);
        when(jobMapper.update(isNull(), any())).thenReturn(3);
        when(blacklistMapper.selectCount(any())).thenReturn(0L);
        when(blacklistMapper.insert(any(BlacklistEntity.class))).thenReturn(1);
        when(blacklistMapper.delete(any())).thenReturn(1);

        Map<String, Object> marked = service.markBossJobAgency(42L, true);
        assertNotNull(marked);
        assertEquals(true, marked.get("success"));
        assertEquals(1, marked.get("isAgency"));
        assertEquals(3, marked.get("updatedCount"));
        assertEquals(true, marked.get("blacklisted"));
        verify(blacklistMapper).insert(argThat((BlacklistEntity entity) ->
                entity != null && "company".equals(entity.getType()) && "某某人力咨询".equals(entity.getValue())));

        Map<String, Object> unmarked = service.markBossJobAgency(42L, false);
        assertNotNull(unmarked);
        assertEquals(0, unmarked.get("isAgency"));
        assertEquals(false, unmarked.get("blacklisted"));
        verify(blacklistMapper).delete(any());

        BossAnalyticsController controller = new BossAnalyticsController(service);
        ResponseEntity<Map<String, Object>> missingResp = controller.markAgency(999L, Map.of("agency", true));
        assertEquals(HttpStatus.NOT_FOUND, missingResp.getStatusCode());

        ResponseEntity<Map<String, Object>> okResp = controller.markAgency(42L, Map.of("agency", true));
        assertEquals(HttpStatus.OK, okResp.getStatusCode());
    }

    @Test
    void insertBossJobInheritsAgencyFlagFromCompany() {
        BossJobDataMapper jobMapper = mock(BossJobDataMapper.class);
        BossService service = new BossService(null, null, null, null, jobMapper, null);

        when(jobMapper.selectCount(any())).thenReturn(1L);
        BossJobDataEntity entity = new BossJobDataEntity();
        entity.setCompanyName("已知中介公司");
        service.insertBossJob(entity);

        assertEquals(1, entity.getIsAgency());
        verify(jobMapper).insert(entity);
    }
}
