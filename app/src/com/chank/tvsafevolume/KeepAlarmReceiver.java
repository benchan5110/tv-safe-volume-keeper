package com.chank.tvsafevolume;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * fallback 用：單次鬧鐘響完，補一次檢查，再排下一次（自我續期）。
 * 只有 JobScheduler 不可用的機型才會走到這裡。
 */
public class KeepAlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult pr = goAsync();
        final Context app = context.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Guard.run(app);
                    if (Prefs.isEnabled(app) && !Prefs.isPaused(app)) {
                        Scheduler.schedule(app);
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (pr != null) {
                        try {
                            pr.finish();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }, "guard-alarm");
        t.setDaemon(true);
        t.start();
    }
}
