package com.chank.tvsafevolume;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class KeepAlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Keeper.isApplied(context)) {
            Keeper.apply(context);
        }
    }
}
