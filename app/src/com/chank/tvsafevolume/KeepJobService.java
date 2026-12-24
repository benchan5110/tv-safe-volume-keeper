package com.chank.tvsafevolume;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;

/** 低頻檢查：只在值被系統改回去時才補寫，而且一定在背景執行緒做。 */
public class KeepJobService extends JobService {

    private volatile boolean stopped = false;

    @Override
    public boolean onStartJob(final JobParameters params) {
        stopped = false;
        final Context app = getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!stopped) {
                        Guard.run(app);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try {
                        jobFinished(params, false);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "guard-job");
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
