package com.pzhu.eduadmin.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事务提交后再执行的通知/外部副作用。
 *
 * <p>服务层内部调用家长通知时，若直接执行会出现“事务还没提交就先发通知”，
 * 一旦后续落库失败回滚，家长已经收到了错误消息。这里统一挂到 afterCommit；
 * 无事务上下文（如定时任务、单测）则立即执行。</p>
 */
@Slf4j
public final class AfterCommitNotifier {

    private AfterCommitNotifier() {
    }

    public static void run(Runnable task) {
        if (task == null) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    safelyRun(task);
                }
            });
        } else {
            safelyRun(task);
        }
    }

    private static void safelyRun(Runnable task) {
        try {
            task.run();
        } catch (Exception e) {
            log.warn("事务后置任务执行失败: {}", e.getMessage());
        }
    }
}
