package com.chank.tvsafevolume;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 低頻檢查排程。
 *
 * v2.1：部分國產 TV ROM 把 JobScheduler 精簡 / 停用，schedule() 會直接返回失敗，
 * 咁守護就只會在開機時跑一次。現在偵測到排程失敗就 fallback 去「單次鬧鐘自我續期」
 * （每 6 小時一次，由 receiver 重新排下一次），唔會用 setRepeating 造成密集喚醒。
 */
public final class Scheduler {

    private static final int JOB_ID = 1001;
    private static final int REQ = 1002;
    private static final long PERIOD = 6L * 60L * 60L * 1000L;

    private Scheduler() {
    }

    public static void schedule(Context c) {
        if (scheduleJob(c)) {
            cancelAlarm(c);
            return;
        }
        scheduleAlarm(c);
    }

    public static void cancel(Context c) {
        cancelJob(c);
        cancelAlarm(c);
    }

    private static boolean scheduleJob(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) {
                return false;
            }
            JobInfo.Builder b = new JobInfo.Builder(JOB_ID,
                    new ComponentName(c.getApplicationContext(), KeepJobService.class));
            b.setPersisted(true);
            b.setPeriodic(PERIOD);
            b.setRequiresDeviceIdle(false);
            b.setRequiresCharging(false);
            return js.schedule(b.build()) == JobScheduler.RESULT_SUCCESS;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void cancelJob(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                js.cancel(JOB_ID);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 單次、非精確鬧鐘；響完由 receiver 再排下一次。 */
    private static void scheduleAlarm(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = alarmIntent(c);
            if (pi == null) {
                return;
            }
            long at = System.currentTimeMillis() + PERIOD;
            if (Build.VERSION.SDK_INT >= 23) {
                // 用牆鐘時間 + allow-while-idle，深度待機都比較有機會補跑；
                // 非 setExact，唔需要 SCHEDULE_EXACT_ALARM 權限
                am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi);
            } else {
                am.set(AlarmManager.RTC, at, pi);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cancelAlarm(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = alarmIntent(c);
            if (am != null && pi != null) {
                am.cancel(pi);
            }
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent alarmIntent(Context c) {
        try {
            Intent i = new Intent(c, KeepAlarmReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            return PendingIntent.getBroadcast(c, REQ, i, flags);
        } catch (Throwable t) {
            return null;
        }
    }
}
