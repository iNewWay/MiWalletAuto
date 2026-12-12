package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机后重新挂上每天的闹钟。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Scheduler.schedule(context);
            HookLog.log(context, "开机完成，已重设自动运行闹钟");
            // 有 root 的话顺手把「不被系统掐掉」的几项设好
            RunLauncher.hardenWithRoot(context);
        } else {
            // 手动广播（自检用）
            Scheduler.schedule(context);
            RunLauncher.hardenWithRoot(context);
            HookLog.log(context, "已重设闹钟并执行 root 强化");
        }
    }
}