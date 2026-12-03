package com.getjobs.worker.boss;

import com.getjobs.application.service.BossService;
import com.getjobs.worker.utils.PlaywrightUtil;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BossSliderPauseTest {

    @Test
    void pausesImmediatelyWithCheckpointWhenSecurityVerifyUrlDetected() {
        BossService bossService = mock(BossService.class);
        Boss boss = new Boss(bossService, null, null);
        BossConfig config = new BossConfig();
        config.setCityCode(List.of("101010100", "101020100"));
        config.setKeywords(List.of("Java", "Go"));
        config.setDebugger(true);
        boss.setConfig(config);
        boss.setProgressCallback((msg, cur, total) -> {});
        boss.setShouldStopCallback(() -> false);

        Page page = mock(Page.class);
        when(page.url()).thenReturn("https://www.zhipin.com/web/user/safe/verify-slider?callback=test");
        boss.setPage(page);

        try (var ignored = mockStatic(PlaywrightUtil.class)) {
            BossSliderVerifyException ex = assertThrows(BossSliderVerifyException.class, boss::execute);
            BossPauseCheckpoint cp = ex.getCheckpoint();
            assertNotNull(cp);
            assertEquals(0, cp.cityIndex());
            assertEquals(0, cp.keywordIndex());
            assertEquals("101010100", cp.cityCode());
            assertEquals("Java", cp.keyword());
            assertEquals(0, cp.jobIndex());
            assertTrue(cp.verifyUrl().contains("verify-slider"));
        }

        // 只导航了首个城市的首个关键词，未继续向下遍历第二个关键词
        verify(page, times(1)).navigate(contains("city=101010100"), any(Page.NavigateOptions.class));
        verify(page, never()).navigate(contains("query=Go"), any(Page.NavigateOptions.class));
        verify(page, never()).navigate(contains("city=101020100"), any(Page.NavigateOptions.class));
    }

    @Test
    void resumesFromCheckpointSkippingEarlierCitiesKeywordsAndJobs() {
        BossService bossService = mock(BossService.class);
        Boss boss = new Boss(bossService, null, null);
        BossConfig config = new BossConfig();
        config.setCityCode(List.of("101010100", "101020100"));
        config.setKeywords(List.of("Java", "Go"));
        config.setDebugger(true);
        config.setWaitTime("1");
        boss.setConfig(config);
        boss.setProgressCallback((msg, cur, total) -> {});
        boss.setShouldStopCallback(() -> false);
        boss.setResumeCheckpoint(new BossPauseCheckpoint(
                1, 1, "101020100", "Go", 1, 2, 0,
                "https://www.zhipin.com/web/passport/zp/verify.html", System.currentTimeMillis()
        ));

        Page page = mock(Page.class);
        when(page.url()).thenReturn("https://www.zhipin.com/web/geek/jobs?city=101020100&query=Go");

        when(page.waitForSelector(anyString(), any(Page.WaitForSelectorOptions.class))).thenReturn(null);

        Locator footer = mock(Locator.class);
        when(footer.count()).thenReturn(1);
        when(footer.first()).thenReturn(footer);
        when(footer.isVisible()).thenReturn(true);
        when(page.locator("div#footer, #footer")).thenReturn(footer);

        Locator cards = mock(Locator.class);
        Locator card0 = mock(Locator.class);
        Locator card1 = mock(Locator.class);
        when(cards.count()).thenReturn(2);
        when(cards.nth(0)).thenReturn(card0);
        when(cards.nth(1)).thenReturn(card1);
        when(page.locator("//ul[contains(@class, 'rec-job-list')]//li[contains(@class, 'job-card-box')]")).thenReturn(cards);

        Locator cardSelector = mock(Locator.class);
        when(cardSelector.count()).thenReturn(2);
        when(page.locator(Locators.JOB_LIST_SELECTOR)).thenReturn(cardSelector);
        when(page.waitForResponse(any(java.util.function.Predicate.class), any(Runnable.class))).thenAnswer(invocation -> {
            Runnable action = invocation.getArgument(1);
            if (action != null) {
                action.run();
            }
            return null;
        });

        boss.setPage(page);

        try (var ignored = mockStatic(PlaywrightUtil.class)) {
            int delivered = boss.execute();
            assertEquals(0, delivered);
        }

        verify(page, never()).navigate(contains("city=101010100"), any(Page.NavigateOptions.class));
        verify(page, never()).navigate(contains("query=Java"), any(Page.NavigateOptions.class));
        verify(page, times(1)).navigate(contains("city=101020100"), any(Page.NavigateOptions.class));
        verify(page, times(1)).navigate(contains("query=Go"), any(Page.NavigateOptions.class));
        verify(card0, never()).click();
        verify(card1, times(1)).click();
    }

    @Test
    void detectsAllKnownBossSecurityVerifyUrls() {
        assertTrue(Boss.isSecurityVerifyUrl("https://www.zhipin.com/web/user/safe/verify-slider"));
        assertTrue(Boss.isSecurityVerifyUrl("https://www.zhipin.com/web/passport/zp/verify.html"));
        assertTrue(Boss.isSecurityVerifyUrl("https://www.zhipin.com/web/passport/zp/security"));
        assertTrue(Boss.isSecurityVerifyUrl("https://www.zhipin.com/security-check"));
        assertFalse(Boss.isSecurityVerifyUrl("https://www.zhipin.com/web/geek/jobs?city=101010100"));
        assertFalse(Boss.isSecurityVerifyUrl(null));
    }
}
