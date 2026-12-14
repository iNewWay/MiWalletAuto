package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 每天定时触发：先起一个短命前台服务保活，再后台静默执行。 */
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
        HookLog.log(context, "闹钟到点，起保活服务");
        try {
            Intent si = new Intent(context, RunService.class);
            si.putExtra("force", false);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(si);
            else context.startService(si);
        } catch (Throwable t) {
            HookLog.log(context, "保活服务起不来（" + t.getClass().getSimpleName() + "），改为直接执行");
            RunLauncher.launch(context, false);
        }
    }
}