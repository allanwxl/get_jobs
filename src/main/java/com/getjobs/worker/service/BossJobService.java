package com.getjobs.worker.service;

import com.getjobs.application.service.ConfigService;
import com.getjobs.worker.boss.Boss;
import com.getjobs.worker.boss.BossConfig;
import com.getjobs.worker.boss.BossPauseCheckpoint;
import com.getjobs.worker.boss.BossSliderVerifyException;
import com.getjobs.worker.dto.JobProgressMessage;
import com.getjobs.worker.manager.PlaywrightManager;
import com.microsoft.playwright.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Boss直聘任务服务
 * 管理Boss平台的投递任务执行和状态
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BossJobService implements JobPlatformService {
    private static final String PLATFORM = "boss";

    private final PlaywrightManager playwrightManager;
    private final ConfigService configService;
    private final ObjectProvider<Boss> bossProvider;

    // 任务运行状态
    private volatile boolean isRunning = false;
    // 停止标志
    private volatile boolean shouldStop = false;
    // 本次任务的开始时间（毫秒），用于判断任务是不是卡死了
    private volatile long runningSince = 0L;
    // 暂停状态（例如遇到滑块验证）
    private volatile boolean isPaused = false;
    private volatile String pauseReason = null;
    private volatile String pauseMessage = null;
    private volatile BossPauseCheckpoint pauseCheckpoint = null;
    private volatile int accumulatedDeliveredCount = 0;

    @Override
    public void executeDelivery(Consumer<JobProgressMessage> progressCallback) {
        if (isRunning) {
            progressCallback.accept(JobProgressMessage.warning(PLATFORM, "任务已在运行中"));
            return;
        }
        clearPauseState();
        runDeliveryInternal(null, progressCallback);
    }

    /**
     * 从滑块暂停断点恢复投递任务
     */
    public void resumeDelivery(Consumer<JobProgressMessage> progressCallback) {
        if (isRunning) {
            progressCallback.accept(JobProgressMessage.warning(PLATFORM, "任务已在运行中"));
            return;
        }
        BossPauseCheckpoint checkpoint = this.pauseCheckpoint;
        if (!isPaused || checkpoint == null) {
            progressCallback.accept(JobProgressMessage.warning(PLATFORM, "当前没有可恢复的暂停任务"));
            return;
        }
        runDeliveryInternal(checkpoint, progressCallback);
    }

    private void runDeliveryInternal(BossPauseCheckpoint checkpoint, Consumer<JobProgressMessage> progressCallback) {
        try {
            // 浏览器可能已经被关掉（手动关窗口 / Chrome 崩溃），这时各字段仍非空，
            // 但每个操作都会抛 TargetClosedError。先确保浏览器可用，必要时重新拉起。
            progressCallback.accept(JobProgressMessage.info(PLATFORM, "检查浏览器状态..."));
            playwrightManager.ensureReady();

            // 获取Boss页面实例
            Page page = playwrightManager.getBossPage();
            if (page == null) {
                progressCallback.accept(JobProgressMessage.error(PLATFORM, "Boss页面未初始化"));
                return;
            }

            // 检查是否已登录
            if (!playwrightManager.isLoggedIn(PLATFORM)) {
                progressCallback.accept(JobProgressMessage.error(PLATFORM, "请先登录Boss直聘"));
                return;
            }

            if (checkpoint != null && isBossOnSecurityVerifyPage()) {
                String msg = "检测到浏览器仍停留在滑块验证页，请先在 Chrome 中完成滑块验证后再点击继续投递";
                this.pauseMessage = msg;
                progressCallback.accept(JobProgressMessage.paused(PLATFORM, msg, checkpoint.jobIndex(), checkpoint.totalJobs()));
                return;
            }

            // 通过校验后再标记运行
            isRunning = true;
            shouldStop = false;
            isPaused = false;
            pauseReason = null;
            pauseMessage = null;
            runningSince = System.currentTimeMillis();

            // 暂停后台登录监控，避免与投递流程并发访问同一Page
            playwrightManager.pauseBossMonitoring();

            // 加载配置（统一从 boss_config 专表读取）
            BossConfig config = configService.getBossConfig();
            boolean debugMode = Boolean.TRUE.equals(config.getDebugger());
            log.info("Boss配置加载完成: debugger={}, enableAI={}, keywords={}", debugMode, config.getEnableAI(), config.getKeywords());
            progressCallback.accept(JobProgressMessage.info(PLATFORM,
                    debugMode ? "配置加载成功（当前为调试模式：仅扫描岗位，不投递）" : "配置加载成功（正常投递模式）"));

            if (checkpoint != null) {
                progressCallback.accept(JobProgressMessage.info(PLATFORM,
                        String.format("从断点继续任务：关键词[%s]，第 %d 个岗位起...", checkpoint.keyword(), checkpoint.jobIndex() + 1)));
            } else {
                progressCallback.accept(JobProgressMessage.info(PLATFORM, "开始投递任务..."));
            }

            // 创建Boss实例并执行投递
            Boss.ProgressCallback bossCallback = (message, current, total) -> {
                if (current != null && total != null) {
                    progressCallback.accept(JobProgressMessage.progress(PLATFORM, message, current, total));
                } else {
                    progressCallback.accept(JobProgressMessage.info(PLATFORM, message));
                }
            };

            Boss boss = bossProvider.getObject();
            boss.setPage(page);
            boss.setConfig(config);
            boss.setProgressCallback(bossCallback);
            boss.setShouldStopCallback(this::shouldStop);
            boss.setResumeCheckpoint(checkpoint);
            boss.prepare();

            // 整个投递流程必须跑在 Playwright 专用线程上。
            // 原来跑在 ForkJoinPool 上，会和 scheduling-1 的登录监控同时操作同一条
            // Playwright 连接，导航被打断报 net::ERR_ABORTED，整个任务直接挂掉。
            int segmentDelivered = playwrightManager.callOnPlaywright(boss::execute);
            int totalDelivered = accumulatedDeliveredCount + segmentDelivered;
            boolean stoppedByUser = shouldStop;
            clearPauseState();

            if (stoppedByUser) {
                progressCallback.accept(JobProgressMessage.warning(PLATFORM,
                        String.format("投递任务已停止，本次共发起%d个聊天", totalDelivered)));
            } else {
                progressCallback.accept(JobProgressMessage.success(PLATFORM,
                        String.format("投递任务完成，共发起%d个聊天", totalDelivered)));
            }
        } catch (BossSliderVerifyException pauseEx) {
            BossPauseCheckpoint cp = pauseEx.getCheckpoint();
            if (cp != null) {
                accumulatedDeliveredCount += cp.segmentDeliveredCount();
                this.pauseCheckpoint = cp;
            }
            this.isPaused = true;
            this.pauseReason = "SLIDER_VERIFY";
            this.pauseMessage = buildPauseMessage(cp);
            log.warn("Boss投递任务因滑块验证暂停: cityCode={}, keyword={}, jobIndex={}/{}, url={}",
                    cp != null ? cp.cityCode() : "",
                    cp != null ? cp.keyword() : "",
                    cp != null ? cp.jobIndex() : 0,
                    cp != null ? cp.totalJobs() : 0,
                    cp != null ? cp.verifyUrl() : "");
            progressCallback.accept(JobProgressMessage.paused(
                    PLATFORM,
                    this.pauseMessage,
                    cp != null ? cp.jobIndex() : null,
                    cp != null ? cp.totalJobs() : null));
        } catch (Exception e) {
            clearPauseState();
            log.error("Boss投递任务执行失败", e);
            progressCallback.accept(JobProgressMessage.error(PLATFORM, "投递失败: " + e.getMessage()));
        } finally {
            isRunning = false;
            shouldStop = false;
            runningSince = 0L;
            // 恢复后台登录监控
            try {
                playwrightManager.resumeBossMonitoring();
            } catch (Exception ignored) {}
        }
    }

    private String buildPauseMessage(BossPauseCheckpoint cp) {
        if (cp == null || cp.keyword() == null || cp.keyword().isBlank()) {
            return "检测到Boss直聘滑块验证，已暂停爬取进程。请在 Chrome 浏览器中手动完成验证后点击“继续投递”。";
        }
        if (cp.totalJobs() > 0) {
            return String.format("检测到Boss直聘滑块验证，已暂停爬取（关键词：%s，进度 %d/%d）。请在 Chrome 浏览器中完成验证后点击“继续投递”。",
                    cp.keyword(), cp.jobIndex(), cp.totalJobs());
        }
        return String.format("检测到Boss直聘滑块验证，已暂停爬取（关键词：%s）。请在 Chrome 浏览器中完成验证后点击“继续投递”。",
                cp.keyword());
    }

    /**
     * 检查当前 Boss 页面是否仍停留在滑块/安全验证页。
     */
    public boolean isBossOnSecurityVerifyPage() {
        try {
            return playwrightManager.callOnPlaywright(() -> {
                Page bossPage = playwrightManager.getBossPage();
                if (bossPage == null || bossPage.isClosed()) {
                    return false;
                }
                return Boss.isSecurityVerifyUrl(bossPage.url());
            });
        } catch (Exception e) {
            log.debug("检测Boss安全验证页状态失败: {}", e.getMessage());
            return false;
        }
    }

    public void clearPauseState() {
        isPaused = false;
        pauseReason = null;
        pauseMessage = null;
        pauseCheckpoint = null;
        accumulatedDeliveredCount = 0;
    }

    public boolean isPaused() {
        return isPaused;
    }

    @Override
    public void stopDelivery() {
        if (!isRunning) {
            if (isPaused) {
                log.info("取消处于暂停状态的Boss投递任务");
                clearPauseState();
            }
            return;
        }
        log.info("收到停止Boss投递任务的请求");
        shouldStop = true;

        // shouldStop 只在投递流程的检查点生效；如果任务卡在某个 Playwright 调用里，
        // 它永远看不到这个标志，isRunning 就会一直是 true，把"开始投递"永久堵死。
        // 这里给它一段时间自行退出，超时就强制把状态复位，至少让界面能重新发起任务。
        new Thread(() -> {
            long deadline = System.currentTimeMillis() + FORCE_RESET_GRACE_MS;
            while (isRunning && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            if (isRunning) {
                log.warn("Boss投递任务在 {} 秒内未响应停止指令，强制复位运行状态（后台可能仍有残留操作）",
                        FORCE_RESET_GRACE_MS / 1000);
                isRunning = false;
                runningSince = 0L;
                clearPauseState();
                try {
                    playwrightManager.resumeBossMonitoring();
                } catch (Exception ignored) {}
            }
        }, "boss-stop-watchdog").start();
    }

    /** 停止指令发出后，等待任务自行退出的宽限时间 */
    private static final long FORCE_RESET_GRACE_MS = 15_000L;

    /** 任务已经跑了多久（毫秒）；没在跑返回 0 */
    public long runningForMillis() {
        long since = runningSince;
        return since == 0L ? 0L : System.currentTimeMillis() - since;
    }

    @Override
    public Map<String, Object> getStatus() {
        Map<String, Object> status = new HashMap<>();
        status.put("platform", PLATFORM);
        status.put("isRunning", isRunning);
        status.put("isPaused", isPaused);
        status.put("taskStatus", isRunning ? "running" : (isPaused ? "paused" : "idle"));
        status.put("isLoggedIn", playwrightManager.isLoggedIn(PLATFORM));
        status.put("pauseReason", pauseReason);
        status.put("pauseMessage", pauseMessage);
        BossPauseCheckpoint cp = pauseCheckpoint;
        if (isPaused && cp != null) {
            Map<String, Object> cpMap = new HashMap<>();
            cpMap.put("cityCode", cp.cityCode());
            cpMap.put("keyword", cp.keyword());
            cpMap.put("jobIndex", cp.jobIndex());
            cpMap.put("totalJobs", cp.totalJobs());
            cpMap.put("deliveredCount", accumulatedDeliveredCount);
            cpMap.put("verifyUrl", cp.verifyUrl());
            cpMap.put("pausedAt", cp.pausedAt());
            status.put("checkpoint", cpMap);
        } else {
            status.put("checkpoint", null);
        }
        return status;
    }

    @Override
    public String getPlatformName() {
        return PLATFORM;
    }

    @Override
    public boolean isRunning() {
        return isRunning;
    }

    /**
     * 检查是否应该停止
     * 供Boss.java调用
     */
    public boolean shouldStop() {
        return shouldStop;
    }

    
}
