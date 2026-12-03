package com.getjobs.worker.boss;

/**
 * Boss直聘投递/扫描任务暂停断点信息。
 */
public record BossPauseCheckpoint(
        int cityIndex,
        int keywordIndex,
        String cityCode,
        String keyword,
        int jobIndex,
        int totalJobs,
        int segmentDeliveredCount,
        String verifyUrl,
        long pausedAt
) {}
