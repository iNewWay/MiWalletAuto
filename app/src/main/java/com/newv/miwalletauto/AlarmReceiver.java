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
        // 顺手把钱包侧开关文件补一遍（钱包那边万一被清数据/丢文件，这里自愈）
        try {
            WalletSwitch.write(context, Prefs.autoRun(context));
        } catch (Throwable ignored) {
        }
        if (!Prefs.autoEnabled(context)) return;
        // 不再因为“今天已经领过”就跳过：页面一天可能给两轮，领没领到由页面自己判断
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