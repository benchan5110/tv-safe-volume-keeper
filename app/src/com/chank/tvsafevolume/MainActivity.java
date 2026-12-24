package com.chank.tvsafevolume;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * v3.1 重點：**介面唔再直接讀系統設定**。
 *
 * 舊版 onCreate / onResume 會在主執行緒做 3~6 次 Settings.Global 讀取，
 * 再加 refresh() 內 line() 的另外 3 次（低端電視盒上每次都是一次 binder 往返），
 * 開 App 或由背景返回就會明顯卡頓，甚至 ANR —— 這正是「電視卡死」的來源之一。
 *
 * 現在改成：背景執行緒讀一次快照 → runOnUiThread 純文字渲染。
 * 另外補上 isDestroyed() 檢查，以及暫停原因改讀 Prefs（唔再讀會被重置的 Keeper 錯誤碼）。
 */
public class MainActivity extends Activity {

    /** 兩種方案都寫齊，因為國內部分 ROM 會拒絕 pm grant，但 settings put 仍然可行。 */
    private static final String ADB_SCRIPT =
            "# Plan A - grant once (AOSP / Google TV / most Chinese ROMs)\n"
                    + "adb shell pm grant com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS\n"
                    + "\n"
                    + "# Plan B - if Plan A is rejected, write the settings directly\n"
                    + "adb shell settings put global safe_media_volume_enabled 0\n"
                    + "adb shell settings put global audio_safe_volume_state 3\n"
                    + "adb shell settings put global audio_safe_csd_next_warning 4102444800\n"
                    + "adb shell settings get global safe_media_volume_enabled\n";

    private TextView permView;
    private TextView statusView;
    private TextView valuesView;
    private TextView hintView;

    private Button applyBtn;
    private Button stopBtn;
    private Button recheckBtn;
    private Button scriptBtn;
    /** v3.5：只有「本機未實作」時才顯示，讓用戶可以選擇照樣強制寫入 */
    private Button forceBtn;
    private LinearLayout forceRow;
    /** v3.6：Google TV 專項開關 */
    private Button battBtn;
    private Button appInfoBtn;

    private volatile boolean busy = false;
    private boolean compact = false;

    /** 刷新完成後的回呼（在 UI 執行緒），只帶「核心設定是否生效」 */
    private interface RefreshCallback {
        void onSnapshot(boolean applied);
    }

    /** 每次刷新遞增，舊的回呼結果直接丟棄，避免快速切換時畫面跳字 */
    private volatile int token = 0;

    /** 背景讀回來的唯讀快照：全部欄位只在背景執行緒寫、在 UI 執行緒讀 */
    private static final class Snapshot {
        boolean perm;
        boolean applied;
        boolean enabled;
        boolean paused;
        int fail;
        int softCode;
        int pauseCode;
        String softDetail = "";
        String pauseDetail = "";
        long lastOk;
        long lastCheck;
        boolean jobPending;
        boolean wdPending;
        boolean periodicAlarm;
        /** v3.5 */
        boolean unsupported;
        boolean forced;
        int cap;
        /** v3.6：Google TV 上「守護會唔會靜靜死」的三項健康指標 */
        boolean battExempt;
        int bucket;
        int autoRevoke;
        String vEnabled = "";
        String vState = "";
        String vCsd = "";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        compact = getResources().getConfiguration().screenHeightDp < 620;
        setContentView(buildUi());
        refresh();
        if (applyBtn != null) {
            applyBtn.post(new Runnable() {
                @Override
                public void run() {
                    if (isFinishing() || isDestroyedCompat()) {
                        return;
                    }
                    applyBtn.requestFocus();
                }
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            refresh();
        }
    }

    private boolean isDestroyedCompat() {
        try {
            return Build.VERSION.SDK_INT >= 17 && isDestroyed();
        } catch (Throwable t) {
            return false;
        }
    }

    private int sz(int normal, int small) {
        return compact ? small : normal;
    }

    private View buildUi() {
        final int pad = dp(sz(28, 18));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0F1115"));
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(getString(R.string.title) + " " + getString(R.string.version));
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(30, 23));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title, lpMatchWrap());

        TextView sub = new TextView(this);
        sub.setText(R.string.subtitle);
        sub.setTextColor(Color.parseColor("#8FA0B5"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(13, 11));
        sub.setMaxLines(2);
        sub.setPadding(0, dp(sz(4, 2)), 0, dp(sz(4, 2)));
        root.addView(sub, lpMatchWrap());

        TextView dev = new TextView(this);
        dev.setText(getString(R.string.device, brand(), Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT));
        dev.setTextColor(Color.parseColor("#5E6C7E"));
        dev.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(12, 10));
        dev.setPadding(0, 0, 0, dp(sz(12, 8)));
        root.addView(dev, lpMatchWrap());

        permView = new TextView(this);
        permView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(17, 14));
        permView.setPadding(dp(14), dp(sz(10, 7)), dp(14), dp(sz(10, 7)));
        permView.setBackground(roundRect("#1B2029", 12));
        root.addView(permView, lpMatchWrap());

        statusView = new TextView(this);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(22, 18));
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setPadding(0, dp(sz(16, 9)), 0, dp(sz(6, 3)));
        root.addView(statusView, lpMatchWrap());

        valuesView = new TextView(this);
        valuesView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(15, 12));
        valuesView.setTextColor(Color.parseColor("#B9C6D6"));
        valuesView.setLineSpacing(dp(sz(5, 3)), 1f);
        root.addView(valuesView, lpMatchWrap());

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, dp(sz(18, 11)), 0, 0);

        applyBtn = makeButton(getString(R.string.btn_apply), R.drawable.btn_primary);
        applyBtn.setId(View.generateViewId());
        applyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doApply();
            }
        });

        stopBtn = makeButton(getString(R.string.btn_restore), R.drawable.btn_danger);
        stopBtn.setId(View.generateViewId());
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doRestore();
            }
        });

        row1.addView(applyBtn, lpWeight());
        row1.addView(space(dp(12)));
        row1.addView(stopBtn, lpWeight());
        root.addView(row1, lpMatchWrap());

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(sz(10, 7)), 0, 0);

        recheckBtn = makeButton(getString(R.string.btn_recheck), R.drawable.btn_neutral);
        recheckBtn.setId(View.generateViewId());
        recheckBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // v3.2：用剛讀回來的新快照出 toast。之前讀 lastApplied（上一輪渲染的結果），
                // 剛改完狀態立刻按「重新檢查」會顯示舊結論。
                refresh(new RefreshCallback() {
                    @Override
                    public void onSnapshot(boolean applied) {
                        toast(getString(applied
                                ? R.string.toast_core_on : R.string.toast_core_off));
                    }
                });
            }
        });

        scriptBtn = makeButton(getString(R.string.btn_script), R.drawable.btn_neutral);
        scriptBtn.setId(View.generateViewId());
        scriptBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("adb", ADB_SCRIPT));
                    toast(getString(R.string.toast_copied));
                }
            }
        });

        row2.addView(recheckBtn, lpWeight());
        row2.addView(space(dp(12)));
        row2.addView(scriptBtn, lpWeight());
        root.addView(row2, lpMatchWrap());

        // v3.6：Google TV 專項 —— 兩個都只係「帶你去系統開關」，唔會偷偷改設定
        battBtn = makeButton(getString(R.string.btn_battery), R.drawable.btn_neutral);
        battBtn.setId(View.generateViewId());
        battBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestBatteryExempt();
            }
        });

        appInfoBtn = makeButton(getString(R.string.btn_appinfo), R.drawable.btn_neutral);
        appInfoBtn.setId(View.generateViewId());
        appInfoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAppSettings();
            }
        });

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setPadding(0, dp(sz(10, 7)), 0, 0);
        row3.addView(battBtn, lpWeight());
        row3.addView(space(dp(12)));
        row3.addView(appInfoBtn, lpWeight());
        root.addView(row3, lpMatchWrap());

        // v3.5：只在「本機未實作安全音量」時出現，避免正常用戶誤按
        forceBtn = makeButton(getString(R.string.btn_force), R.drawable.btn_neutral);
        forceBtn.setId(View.generateViewId());
        forceBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doApply(true);
            }
        });
        LinearLayout forceRowView = new LinearLayout(this);
        forceRowView.setOrientation(LinearLayout.HORIZONTAL);
        forceRowView.setPadding(0, dp(sz(10, 7)), 0, 0);
        forceRowView.addView(forceBtn, lpWeight());
        forceRowView.setVisibility(View.GONE);
        root.addView(forceRowView, lpMatchWrap());
        forceRow = forceRowView;

        linkFocus();

        hintView = new TextView(this);
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(12, 10));
        hintView.setTextColor(Color.parseColor("#7F8CA0"));
        hintView.setPadding(0, dp(sz(16, 9)), 0, dp(4));
        hintView.setLineSpacing(dp(3), 1f);
        root.addView(hintView, lpMatchWrap());

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#0F1115"));
        sv.setFillViewport(true);
        sv.setFocusable(false);
        sv.setFocusableInTouchMode(false);
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private void linkFocus() {
        applyBtn.setNextFocusRightId(stopBtn.getId());
        stopBtn.setNextFocusLeftId(applyBtn.getId());
        recheckBtn.setNextFocusRightId(scriptBtn.getId());
        scriptBtn.setNextFocusLeftId(recheckBtn.getId());

        applyBtn.setNextFocusDownId(recheckBtn.getId());
        stopBtn.setNextFocusDownId(scriptBtn.getId());
        recheckBtn.setNextFocusUpId(applyBtn.getId());
        scriptBtn.setNextFocusUpId(stopBtn.getId());

        // v3.6：第三行（背景 / 應用程式設定）
        if (battBtn != null && appInfoBtn != null) {
            recheckBtn.setNextFocusDownId(battBtn.getId());
            scriptBtn.setNextFocusDownId(appInfoBtn.getId());
            battBtn.setNextFocusUpId(recheckBtn.getId());
            appInfoBtn.setNextFocusUpId(scriptBtn.getId());
        }

        if (forceBtn != null) {
            // 只在可見時才有意義；GONE 的 View 會被焦點搜尋跳過，唔會卡住
            forceBtn.setNextFocusUpId(battBtn != null ? battBtn.getId() : recheckBtn.getId());
        }
    }

    private void doApply() {
        doApply(false);
    }

    /**
     * v3.5：force=true 表示用戶明知本機可能冇實作，仍要寫入。
     * 正常路徑（force=false）會先探測，冇功能就唔寫，改為顯示「未實作」。
     */
    private void doApply(final boolean force) {
        if (busy) {
            return;
        }
        if (!Keeper.hasPermission(this)) {
            toast(getString(R.string.toast_need_perm));
            return;
        }
        startBusy();
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                try {
                    // v3.3：唔再預先清 paused。舊版在失敗時會靜靜丟掉「已自動暫停」狀態，
                    // 令畫面由「連續 N 次失敗」變成普通「已關閉」，用戶唔知發生咩事。
                    // 現在只在 Guard.enable 真正成功時才由它清 paused。
                    ok = Guard.enable(app, force);
                } catch (Throwable t) {
                    ok = false;
                }
                finishBusy(ok ? getString(R.string.toast_applied)
                        : getString(R.string.fail_apply, errTextFor(Prefs.pauseReasonCode(app),
                        Prefs.pauseReasonDetail(app))));
            }
        }, "apply").start();
    }

    private void doRestore() {
        if (busy) {
            return;
        }
        if (!Keeper.hasPermission(this)) {
            toast(getString(R.string.toast_need_perm));
            return;
        }
        startBusy();
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                try {
                    ok = Guard.disable(app);
                } catch (Throwable t) {
                    ok = false;
                }
                finishBusy(ok ? getString(R.string.toast_restored)
                        : getString(R.string.fail_restore, errText()));
            }
        }, "restore").start();
    }

    private void startBusy() {
        busy = true;
        // v3.2：令正在飛的舊刷新失效，否則它回來時會把「處理中…」覆寫成舊狀態
        token++;
        setButtonsEnabled(false);
        statusView.setText(R.string.status_busy);
        statusView.setTextColor(Color.parseColor("#8FA0B5"));
    }

    private void finishBusy(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                busy = false;
                if (isFinishing() || isDestroyedCompat()) {
                    return;
                }
                setButtonsEnabled(true);
                refresh();
                toast(msg);
            }
        });
    }

    private void setButtonsEnabled(boolean on) {
        Button[] all = new Button[]{applyBtn, stopBtn, recheckBtn, scriptBtn, forceBtn,
                battBtn, appInfoBtn};
        for (Button b : all) {
            if (b != null) {
                b.setEnabled(on);
                b.setAlpha(on ? 1f : 0.5f);
            }
        }
    }

    /** 把 Keeper 錯誤碼轉成本地化文字 */
    private String errText() {
        return errTextFor(Keeper.errCode(), Keeper.errDetail());
    }

    private String errTextFor(int code, String detail) {
        String d = detail == null ? "" : detail;
        if (code == Keeper.ERR_NO_PERM) {
            return getString(R.string.err_no_perm);
        }
        if (code == Keeper.ERR_WRITE) {
            return getString(R.string.err_write, d);
        }
        if (code == Keeper.ERR_MISMATCH) {
            return getString(R.string.err_mismatch, d);
        }
        if (code == Keeper.ERR_UNSUPPORTED) {
            return getString(R.string.err_unsupported);
        }
        return getString(R.string.err_unknown);
    }

    /**
     * v3.6：請求豁免電池優化（免 adb）。
     *
     * Google TV 長期待機，未豁免的 App 會被 App Standby 降級，6 小時 job 可能被拖到
     * 一日起只跑一次甚至唔跑。先試專用對話框（多數 Google TV 有），
     * 唔支援就退到「電池優化」清單頁，由用戶自己揀。
     */
    private void requestBatteryExempt() {
        if (Health.batteryExempt(this)) {
            toast(getString(R.string.toast_batt_ok));
            return;
        }
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            } catch (Throwable ignored) {
            }
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                return;
            } catch (Throwable ignored) {
            }
        }
        openAppSettings();
    }

    /** v3.6：帶用戶去本 App 的系統詳情頁（關「如果未使用則暫停應用程式活動」） */
    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable t2) {
                toast(getString(R.string.toast_no_settings));
            }
        }
    }

    private String brand() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String b = Build.BRAND == null ? "" : Build.BRAND.trim();
        if (m.length() == 0) {
            m = b;
        }
        if (m.length() == 0) {
            m = "Android TV";
        }
        return m;
    }

    /**
     * 觸發一次背景刷新。所有 Settings 讀取、第一次接管、排程自檢都在這裡的 worker 做。
     */
    private void refresh() {
        refresh(null);
    }

    private void refresh(final RefreshCallback cb) {
        final int my = ++token;
        final Context app = getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                Snapshot s = snapshot(app);
                final Snapshot fs = s;
                final int fmy = my;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (fmy != token || isFinishing() || isDestroyedCompat()) {
                            return;
                        }
                        render(fs);
                        if (cb != null) {
                            cb.onSnapshot(fs.applied);
                        }
                    }
                });
            }
        }, "refresh");
        t.setDaemon(true);
        t.start();
    }

    /** 背景執行緒：讀系統設定 + 補做初始化 + 排程自檢，唔會阻塞 UI */
    private Snapshot snapshot(Context c) {
        Snapshot s = new Snapshot();
        try {
            try {
                Guard.adoptIfAlreadyApplied(c);
            } catch (Throwable ignored) {
            }
            s.perm = Keeper.hasPermission(c);
            s.applied = Keeper.isApplied(c);
            s.enabled = Prefs.isEnabled(c);
            s.paused = Prefs.isPaused(c);
            s.fail = Prefs.failCount(c);
            s.lastOk = Prefs.lastOk(c);
            s.softCode = Keeper.softCode();
            s.softDetail = Keeper.softDetail();
            s.pauseCode = Prefs.pauseReasonCode(c);
            s.pauseDetail = Prefs.pauseReasonDetail(c);
            s.vEnabled = Keeper.get(c, Keeper.K_ENABLED);
            s.vState = Keeper.get(c, Keeper.K_STATE);
            s.vCsd = Keeper.get(c, Keeper.K_CSD);

            // v3.5：能力探測。三鍵全無 = 本機冇實作安全音量（入門級 Google TV 常見）
            s.cap = Keeper.probe(c);
            s.unsupported = Prefs.isUnsupported(c);
            s.forced = Prefs.isForced(c);
            if (s.unsupported && s.cap != Keeper.CAP_ABSENT) {
                // 系統更新或用戶強制寫入後 key 真係出現 → 之前「未實作」的判斷作廢
                Prefs.setUnsupported(c, false);
                s.unsupported = false;
            }

            // v3.6：Google TV 三項「守護會唔會靜靜死」指標
            s.battExempt = Health.batteryExempt(c);
            s.bucket = Health.standbyBucket(c);
            s.autoRevoke = Health.autoRevokeExempt(c);

            // 國內 ROM 的清理 / 省電會 cancel 掉 job，被 cancel 之後唔會自己返嚟
            if (s.enabled && !s.paused && s.perm) {
                // v3.3：已啟用但值被 ROM 改走時，舊版要等 6 小時 job 或用戶按「立即套用」。
                // 開 App 見到「待補回」卻唔補，等於白等；這裡即場補一次，
                // 失敗照樣計入 Guard 的 3 次上限，唔會無限重試。
                if (!s.applied) {
                    try {
                        Guard.run(c);
                    } catch (Throwable ignored) {
                    }
                    s.applied = Keeper.isApplied(c);
                    s.enabled = Prefs.isEnabled(c);
                    s.paused = Prefs.isPaused(c);
                    s.fail = Prefs.failCount(c);
                    s.lastOk = Prefs.lastOk(c);
                    s.pauseCode = Prefs.pauseReasonCode(c);
                    s.pauseDetail = Prefs.pauseReasonDetail(c);
                    s.softCode = Keeper.softCode();
                    s.softDetail = Keeper.softDetail();
                    s.vEnabled = Keeper.get(c, Keeper.K_ENABLED);
                    s.vState = Keeper.get(c, Keeper.K_STATE);
                    s.vCsd = Keeper.get(c, Keeper.K_CSD);
                    // v3.6 修正：run() 期間可能剛剛判定「未實作」並清 enabled，
                    // 舊版唔重讀，畫面會顯示「守護中，設定待補回」直到下次刷新
                    s.cap = Keeper.probe(c);
                    s.unsupported = Prefs.isUnsupported(c);
                    s.forced = Prefs.isForced(c);
                }
                try {
                    Scheduler.ensure(c);
                } catch (Throwable ignored) {
                }
                // v3.4：把排程存活狀態讀出來，UI 直接顯示，唔需要用戶自己猜
                s.jobPending = Scheduler.jobPending(c);
                s.wdPending = Scheduler.watchdogPending(c);
                s.periodicAlarm = Scheduler.periodicAlarmPending(c);
            }
            s.lastCheck = Prefs.lastCheck(c);
        } catch (Throwable ignored) {
        }
        return s;
    }

    private void render(Snapshot s) {
        permView.setText(s.perm ? R.string.perm_ok : R.string.perm_missing);
        permView.setTextColor(Color.parseColor(s.perm ? "#6BE39B" : "#FF8A80"));

        String st;
        String color;
        if (!s.perm) {
            st = getString(R.string.status_no_perm);
            color = "#FF8A80";
        } else if (s.unsupported) {
            // v3.5：本機冇實作，唔係故障，亦唔需要守衛
            st = getString(R.string.status_unsupported);
            color = "#9AA7B8";
        } else if (s.paused) {
            // fail 計數有可能是 0（由舊版升級 / SP 寫入失敗），唔好顯示「連續 0 次失敗」
            st = getString(R.string.status_paused, Math.max(s.fail, Guard.MAX_FAIL));
            color = "#FF9F43";
        } else if (!s.enabled) {
            st = getString(R.string.status_off);
            color = "#FFD166";
        } else if (s.applied) {
            st = getString(R.string.status_on);
            color = "#6BE39B";
        } else {
            st = getString(R.string.status_pending);
            color = "#FFD166";
        }
        statusView.setText(st);
        statusView.setTextColor(Color.parseColor(color));

        StringBuilder v = new StringBuilder();
        v.append(line(Keeper.K_ENABLED, s.vEnabled, String.valueOf(Keeper.V_ENABLED)));
        v.append("\n").append(line(Keeper.K_STATE, s.vState, String.valueOf(Keeper.V_STATE)));
        v.append("\n").append(line(Keeper.K_CSD, s.vCsd, String.valueOf(Keeper.V_CSD)));
        // v3.5：一眼看出本機到底有冇呢個功能，唔需要用戶自己用 adb 查
        v.append("\n").append(getString(R.string.diag_cap, capText(s.cap)));

        // v3.6：Google TV 上「守護斷唔斷」其實由呢兩項決定，比排程本身更關鍵
        if (Build.VERSION.SDK_INT >= 23) {
            v.append("\n").append(getString(R.string.diag_bg, s.battExempt
                    ? getString(R.string.bg_exempt)
                    : getString(R.string.bg_bucket,
                    getString(Health.bucketNameRes(s.bucket)))));
        }
        if (s.autoRevoke == 1) {
            v.append("\n").append(getString(R.string.diag_revoke,
                    getString(R.string.revoke_ok)));
        } else if (s.autoRevoke == 0) {
            v.append("\n").append(getString(R.string.diag_revoke,
                    getString(R.string.revoke_warn)));
        }

        if (s.lastOk > 0) {
            v.append("\n").append(getString(R.string.last_ok, fmt(s.lastOk)));
        }
        if (s.lastCheck > 0) {
            v.append("\n").append(getString(R.string.last_check, fmt(s.lastCheck)));
        }
        // v3.4：排程診斷 —— 一眼看出 job / 看門狗 / 週期鬧鐘邊個仍在
        if (s.enabled && !s.paused) {
            String sched;
            if (s.jobPending && s.wdPending) {
                sched = getString(R.string.diag_job_wd);
            } else if (s.jobPending) {
                sched = getString(R.string.diag_job_only);
            } else if (s.periodicAlarm) {
                sched = getString(R.string.diag_alarm);
            } else if (s.wdPending) {
                sched = getString(R.string.diag_wd_only);
            } else {
                sched = getString(R.string.diag_none);
            }
            v.append("\n").append(getString(R.string.diag_sched, sched));
        }
        valuesView.setText(v.toString());

        StringBuilder hint = new StringBuilder();
        if (!s.perm) {
            hint.append(getString(R.string.hint_no_perm));
        } else if (s.unsupported) {
            hint.append(getString(R.string.hint_unsupported));
        } else {
            if (s.paused) {
                // v3.1：讀 Prefs 記住的真實原因，唔再讀會被重置的 Keeper.errCode()
                hint.append(getString(R.string.hint_paused, errTextFor(s.pauseCode, s.pauseDetail)))
                        .append("\n");
            }
            if (s.softCode == Keeper.SOFT_STATE) {
                hint.append(getString(R.string.soft_state, s.softDetail)).append("\n");
            } else if (s.softCode == Keeper.SOFT_CSD) {
                hint.append(getString(R.string.soft_csd)).append("\n");
            }
            // v3.6：Google TV 專項提示 —— 呢兩個係「守護靜靜死」的真正原因
            if (!s.battExempt && Build.VERSION.SDK_INT >= 23) {
                hint.append(getString(R.string.hint_bg)).append("\n");
            }
            if (Health.isRestricted(s.bucket)) {
                hint.append(getString(R.string.hint_restricted)).append("\n");
            }
            hint.append(getString(R.string.hint_normal));
        }
        hintView.setText(hint.toString());

        // v3.5：只在真正需要「強制」時才顯示，避免正常用戶誤按
        if (forceRow != null) {
            forceRow.setVisibility(s.unsupported && !s.forced ? View.VISIBLE : View.GONE);
        }
    }

    private String capText(int cap) {
        if (cap == Keeper.CAP_PRESENT) {
            return getString(R.string.cap_present);
        }
        if (cap == Keeper.CAP_ABSENT) {
            return getString(R.string.cap_absent);
        }
        if (cap == Keeper.CAP_PARTIAL) {
            return getString(R.string.cap_partial);
        }
        return getString(R.string.cap_unknown);
    }

    private String fmt(long ts) {
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(ts));
        } catch (Throwable t) {
            return "";
        }
    }

    /** 單行顯示 key + 值 + 狀態標記，避免在低解像度電視上換行（值已由背景讀好） */
    private String line(String key, String rawValue, String expect) {
        String value = rawValue == null ? "" : rawValue;
        StringBuilder sb = new StringBuilder();
        sb.append(key).append(" = ");
        if (value.length() == 0) {
            sb.append(getString(R.string.key_missing));
            return sb.toString();
        }
        if (value.trim().equals(expect)) {
            sb.append(value);
            return sb.toString();
        }
        if (Keeper.K_CSD.equals(key) && value.indexOf('.') >= 0) {
            sb.append(value).append(getString(R.string.key_decimal, expect));
        } else {
            sb.append(value).append(getString(R.string.key_expect, expect));
        }
        return sb.toString();
    }

    private Button makeButton(String text, int bgRes) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sz(17, 14));
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackgroundResource(bgRes);
        b.setPadding(dp(8), dp(sz(14, 8)), dp(8), dp(sz(14, 8)));
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        return b;
    }

    private GradientDrawable roundRect(String color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(color));
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private View space(int w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(w, 1));
        return v;
    }

    private LinearLayout.LayoutParams lpMatchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams lpWeight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
