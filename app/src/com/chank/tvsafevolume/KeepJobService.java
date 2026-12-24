package com.chank.tvsafevolume;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;

/**
 * 低頻檢查：只在值被系統改回去時才補寫，而且一定在背景執行緒做。
 *
 * v3.1：同一個 service 兼顧兩種 job ——
 *  - Scheduler.JOB_ID：每 6 小時的週期檢查；
 *  - Scheduler.BOOT_JOB_ID：開機 / 更新後延遲 45 秒的一次性補回。
 */
public class KeepJobService extends JobService {

    private volatile boolean stopped = false;

    @Override
    public boolean onStartJob(final JobParameters params) {
        stopped = false;
        final Context app = getApplicationContext();
        final int jobId = params == null ? Scheduler.JOB_ID : params.getJobId();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (stopped) {
                        return;
                    }
                    if (!Prefs.isInited(app)) {
                        Guard.adoptIfAlreadyApplied(app);
                    }
                    boolean active = Prefs.isEnabled(app) && !Prefs.isPaused(app);
                    if (active) {
                        Guard.run(app);
                    }
                    if (jobId == Scheduler.BOOT_JOB_ID && active) {
                        // 開機補回完成後才建立週期守護，避免兩套排程互相覆蓋
                        Scheduler.schedule(app);
                    } else if (!active) {
                        // v3.2：守護已停用／已暫停時，唔應該再每 6 小時叫醒系統
                        Scheduler.cancel(app);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try {
                        jobFinished(params, false);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, jobId == Scheduler.BOOT_JOB_ID ? "guard-boot-job" : "guard-job");
        t.setDaemon(true);
        t.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        stopped = true;
        return false;
    }
}
