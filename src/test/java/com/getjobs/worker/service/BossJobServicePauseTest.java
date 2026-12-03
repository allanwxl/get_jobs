package com.getjobs.worker.service;

import com.getjobs.application.service.ConfigService;
import com.getjobs.worker.boss.Boss;
import com.getjobs.worker.boss.BossConfig;
import com.getjobs.worker.boss.BossPauseCheckpoint;
import com.getjobs.worker.boss.BossSliderVerifyException;
import com.getjobs.worker.dto.JobProgressMessage;
import com.getjobs.worker.manager.PlaywrightManager;
import com.microsoft.playwright.Page;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BossJobServicePauseTest {

    @SuppressWarnings("unchecked")
    private ObjectProvider<Boss> providerOf(Boss... instances) {
        ObjectProvider<Boss> provider = mock(ObjectProvider.class);
        if (instances.length == 1) {
            when(provider.getObject()).thenReturn(instances[0]);
        } else {
            when(provider.getObject()).thenReturn(instances[0], java.util.Arrays.copyOfRange(instances, 1, instances.length));
        }
        return provider;
    }

    private PlaywrightManager mockPlaywright(Page page) {
        PlaywrightManager pm = mock(PlaywrightManager.class);
        when(pm.getBossPage()).thenReturn(page);
        when(pm.isLoggedIn("boss")).thenReturn(true);
        when(pm.callOnPlaywright(any())).thenAnswer(invocation -> {
            Callable<?> task = invocation.getArgument(0);
            return task.call();
        });
        return pm;
    }

    @Test
    void pausesCleanlyAndResumesAccumulatingDeliveredCount() {
        Page page = mock(Page.class);
        when(page.isClosed()).thenReturn(false);
        when(page.url())
                .thenReturn("https://www.zhipin.com/web/user/safe/verify-slider")
                .thenReturn("https://www.zhipin.com/web/geek/jobs");

        PlaywrightManager pm = mockPlaywright(page);
        ConfigService configService = mock(ConfigService.class);
        BossConfig bossConfig = new BossConfig();
        bossConfig.setDebugger(false);
        bossConfig.setKeywords(List.of("Java", "Go"));
        when(configService.getBossConfig()).thenReturn(bossConfig);

        Boss firstBoss = mock(Boss.class);
        BossPauseCheckpoint checkpoint = new BossPauseCheckpoint(
                0, 1, "101010100", "Go", 3, 20, 2,
                "https://www.zhipin.com/web/user/safe/verify-slider", 123456L
        );
        when(firstBoss.execute()).thenThrow(new BossSliderVerifyException(checkpoint));

        Boss secondBoss = mock(Boss.class);
        when(secondBoss.execute()).thenReturn(4);

        BossJobService service = new BossJobService(pm, configService, providerOf(firstBoss, secondBoss));
        List<JobProgressMessage> messages = new ArrayList<>();

        service.executeDelivery(messages::add);

        assertFalse(service.isRunning());
        assertTrue(service.isPaused());
        Map<String, Object> pausedStatus = service.getStatus();
        assertEquals("paused", pausedStatus.get("taskStatus"));
        assertEquals("SLIDER_VERIFY", pausedStatus.get("pauseReason"));
        assertNotNull(pausedStatus.get("checkpoint"));
        assertTrue(messages.stream().anyMatch(m -> "paused".equals(m.getType())));
        verify(pm, times(1)).resumeBossMonitoring();

        // 未过验证前尝试恢复：仍在验证页，保持 paused 且不启动 secondBoss
        List<JobProgressMessage> blockedMessages = new ArrayList<>();
        service.resumeDelivery(blockedMessages::add);
        assertTrue(service.isPaused());
        assertFalse(service.isRunning());
        verify(secondBoss, never()).execute();
        assertTrue(blockedMessages.stream().anyMatch(m -> "paused".equals(m.getType())));

        // 验证通过后恢复执行：传递断点并累加投递数量 (2 + 4 = 6)
        List<JobProgressMessage> resumedMessages = new ArrayList<>();
        service.resumeDelivery(resumedMessages::add);

        assertFalse(service.isPaused());
        assertFalse(service.isRunning());
        assertEquals("idle", service.getStatus().get("taskStatus"));
        verify(secondBoss).setResumeCheckpoint(checkpoint);
        assertTrue(resumedMessages.stream().anyMatch(m -> "success".equals(m.getType()) && m.getMessage().contains("6个聊天")));
    }

    @Test
    void stopDeliveryClearsPausedState() {
        Page page = mock(Page.class);
        when(page.isClosed()).thenReturn(false);
        PlaywrightManager pm = mockPlaywright(page);
        ConfigService configService = mock(ConfigService.class);
        when(configService.getBossConfig()).thenReturn(new BossConfig());

        Boss boss = mock(Boss.class);
        BossPauseCheckpoint checkpoint = new BossPauseCheckpoint(
                0, 0, "101010100", "Java", 0, 0, 0,
                "https://www.zhipin.com/web/user/safe/verify-slider", 123456L
        );
        when(boss.execute()).thenThrow(new BossSliderVerifyException(checkpoint));

        BossJobService service = new BossJobService(pm, configService, providerOf(boss));
        service.executeDelivery(msg -> {});
        assertTrue(service.isPaused());

        service.stopDelivery();

        assertFalse(service.isPaused());
        assertFalse(service.isRunning());
        assertEquals("idle", service.getStatus().get("taskStatus"));
        assertNull(service.getStatus().get("checkpoint"));
    }
}
