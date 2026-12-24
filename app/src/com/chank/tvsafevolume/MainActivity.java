package com.chank.tvsafevolume;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final String GRANT_CMD =
            "adb shell pm grant com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS";

    private TextView statusView;
    private TextView valuesView;
    private TextView hintView;
    private TextView permView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        refresh();
        Scheduler.schedule(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private View buildUi() {
        int pad = dp(28);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0F1115"));
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("音量守衛");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(title, lpMatchWrap());

        TextView sub = new TextView(this);
        sub.setText("維持 Android 安全音量三項設定，重啟或待機後自動補回");
        sub.setTextColor(Color.parseColor("#8FA0B5"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sub.setPadding(0, dp(4), 0, dp(18));
        root.addView(sub, lpMatchWrap());

        permView = new TextView(this);
        permView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        permView.setPadding(dp(18), dp(14), dp(18), dp(14));
        permView.setBackground(roundRect("#1B2029", 12));
        root.addView(permView, lpMatchWrap());

        statusView = new TextView(this);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        statusView.setTextColor(Color.WHITE);
        statusView.setTypeface(statusView.getTypeface(), android.graphics.Typeface.BOLD);
        statusView.setPadding(0, dp(20), 0, dp(8));
        root.addView(statusView, lpMatchWrap());

        valuesView = new TextView(this);
        valuesView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        valuesView.setTextColor(Color.parseColor("#B9C6D6"));
        valuesView.setLineSpacing(dp(6), 1f);
        root.addView(valuesView, lpMatchWrap());

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(22), 0, 0);

        Button apply = makeButton("立即套用", "#2E7D5B");
        apply.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Keeper.hasPermission(MainActivity.this)) {
                    toast("尚未授權，先執行下方 adb 指令");
                    return;
                }
                boolean ok = Keeper.apply(MainActivity.this);
                toast(ok ? "已套用" : "套用失敗");
                refresh();
            }
        });

        Button restore = makeButton("還原預設", "#3A3F4B");
        restore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Keeper.hasPermission(MainActivity.this)) {
                    toast("尚未授權");
                    return;
                }
                boolean ok = Keeper.restore(MainActivity.this);
                Scheduler.cancel(MainActivity.this);
                toast(ok ? "已還原原廠預設" : "還原失敗");
                refresh();
            }
        });

        Button recheck = makeButton("重新檢查", "#2A4A6B");
        recheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refresh();
                toast("已重新檢查");
            }
        });

        Button copy = makeButton("複製授權指令", "#2A4A6B");
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("adb", GRANT_CMD));
                    toast("已複製");
                }
            }
        });

        row.addView(apply, lpWeightWrap());
        row.addView(space(dp(16)));
        row.addView(restore, lpWeightWrap());
        row.addView(space(dp(16)));
        row.addView(recheck, lpWeightWrap());
        row.addView(space(dp(16)));
        row.addView(copy, lpWeightWrap());
        root.addView(row, lpMatchWrap());

        hintView = new TextView(this);
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        hintView.setTextColor(Color.parseColor("#7F8CA0"));
        hintView.setPadding(0, dp(20), 0, dp(8));
        hintView.setLineSpacing(dp(4), 1f);
        root.addView(hintView, lpMatchWrap());

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#0F1115"));
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private void refresh() {
        boolean perm = Keeper.hasPermission(this);

        if (perm) {
            permView.setText("權限：已取得 WRITE_SECURE_SETTINGS ✔");
            permView.setTextColor(Color.parseColor("#6BE39B"));
        } else {
            permView.setText("權限：未取得 ✘  需一次性授權");
            permView.setTextColor(Color.parseColor("#FF8A80"));
        }

        boolean on = Keeper.isApplied(this);
        statusView.setText(on ? "狀態：設定已生效" : "狀態：設定未生效");
        statusView.setTextColor(Color.parseColor(on ? "#6BE39B" : "#FFD166"));

        String s1 = Keeper.get(this, Keeper.K_STATE);
        String s2 = Keeper.get(this, Keeper.K_ENABLED);
        String s3 = Keeper.get(this, Keeper.K_CSD);
        valuesView.setText(
                Keeper.K_STATE + "     = " + (s1.isEmpty() ? "(未設定)" : s1) + "\n"
                        + Keeper.K_ENABLED + "   = " + (s2.isEmpty() ? "(未設定)" : s2) + "\n"
                        + Keeper.K_CSD + " = " + (s3.isEmpty() ? "(未設定)" : s3));

        if (perm) {
            hintView.setText("開機與每 15 分鐘會自動檢查並補回，毋需再操作。\n"
                    + "如要移除，直接解除安裝本 App 即可。");
        } else {
            hintView.setText("在電腦或手機的 adb 上執行以下指令（只需一次）：\n\n"
                    + GRANT_CMD + "\n\n執行完回本頁按「重新檢查」。");
        }
    }

    private Button makeButton(String text, String color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        GradientDrawable bg = roundRect(color, 12);
        b.setBackground(bg);
        b.setPadding(dp(10), dp(14), dp(10), dp(14));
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

    private LinearLayout.LayoutParams lpWeightWrap() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
