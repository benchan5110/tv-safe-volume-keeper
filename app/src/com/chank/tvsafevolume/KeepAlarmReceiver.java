package com.chank.tvsafevolume;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * fallback 用：單次鬧鐘響完，補一次檢查，再排下一次（自我續期）。
 * 只有 JobScheduler 不可用的機型才會走到這裡。
 *
 * v3.1：同時處理「開機後延遲補回」那一發鬧鐘（extra boot=true），
 * 該次唔會再排週期鬧鐘（週期由 Scheduler.schedule 負責，避免兩套排程打架）。
 */
public class KeepAlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final boolean boot = intent != null && intent.getBooleanExtra(Scheduler.EXTRA_BOOT, false);
        final PendingResult pr = goAsync();
        final Context app = context.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!Prefs.isInited(app)) {
                        Guard.adoptIfAlreadyApplied(app);
                    }
                    boolean active = Prefs.isEnabled(app) && !Prefs.isPaused(app);
                    if (active) {
                        Guard.run(app);
                    }
                    // v3.2：開機補回（boot=true）之前唔會建立週期排程，於是 JobScheduler
                    // 不可用的機型開機跑完一次就永久斷守護。兩條路徑都要續期。
                    if (active) {
                        Scheduler.schedule(app);
                    } else {
                        Scheduler.cancel(app);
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
        }, boot ? "guard-boot-alarm" : "guard-alarm");
        t.setDaemon(true);
        t.start();
    }
}
