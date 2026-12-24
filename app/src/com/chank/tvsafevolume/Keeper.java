package com.chank.tvsafevolume;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Reads / writes the three Android "safe volume" global settings.
 * Writing them requires WRITE_SECURE_SETTINGS, which must be granted once over adb:
 *   adb shell pm grant com.chank.tvsafevolume android.permission.WRITE_SECURE_SETTINGS
 */
public final class Keeper {

    public static final String PERM = "android.permission.WRITE_SECURE_SETTINGS";

    public static final String K_STATE = "audio_safe_volume_state";
    public static final String K_ENABLED = "safe_media_volume_enabled";
    public static final String K_CSD = "audio_safe_csd_next_warning";

    public static final String V_STATE = "3";
    public static final String V_ENABLED = "0";
    public static final String V_CSD = "999999.0";

    private Keeper() {
    }

    public static boolean hasPermission(Context c) {
        try {
            return c.checkCallingOrSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean apply(Context c) {
        if (!hasPermission(c)) {
            return false;
        }
        ContentResolver r = c.getContentResolver();
        try {
            Settings.Global.putString(r, K_STATE, V_STATE);
            Settings.Global.putString(r, K_ENABLED, V_ENABLED);
            Settings.Global.putString(r, K_CSD, V_CSD);
            return isApplied(c);
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean restore(Context c) {
        if (!hasPermission(c)) {
            return false;
        }
        ContentResolver r = c.getContentResolver();
        try {
            Settings.Global.putString(r, K_STATE, "0");
            Settings.Global.putString(r, K_ENABLED, "1");
            r.delete(Settings.Global.getUriFor(K_CSD), null, null);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String get(Context c, String key) {
        try {
            String v = Settings.Global.getString(c.getContentResolver(), key);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    public static boolean isApplied(Context c) {
        return V_STATE.equals(get(c, K_STATE))
                && V_ENABLED.equals(get(c, K_ENABLED))
                && V_CSD.equals(get(c, K_CSD));
    }
}
