package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 每天定时触发：当天已完成（含手动跑过）则直接跳过。 */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Scheduler.schedule(context); // 先把明天的闹钟挂上
        if (!Prefs.autoEnabled(context)) return;
        if (Prefs.doneToday(context)) {
            HookLog.log(context, "今天已经完成过，跳过自动运行");
            return;
        }
        Prefs.setManualPending(context, false);
        RunLauncher.launch(context, false);
    }
}
