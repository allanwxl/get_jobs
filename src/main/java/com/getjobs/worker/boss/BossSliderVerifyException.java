package com.getjobs.worker.boss;

import lombok.Getter;

/**
 * 检测到Boss直聘安全/滑块验证时抛出的受控暂停异常，携带恢复断点。
 */
@Getter
public class BossSliderVerifyException extends RuntimeException {
    private final BossPauseCheckpoint checkpoint;

    public BossSliderVerifyException(BossPauseCheckpoint checkpoint) {
        super("检测到Boss直聘滑块验证，已暂停爬取进程: " + (checkpoint != null ? checkpoint.verifyUrl() : ""));
        this.checkpoint = checkpoint;
    }
}
