package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机 / 安装更新 后，把运行所需的东西一次性对齐（全部幂等，可以随便重复跑）：
 *   1) 钱包侧开关文件 mwa_switch —— 不用它的话，钱包进程不知道开关和时间；
 *   2) 每天的定时闹钟 —— 系统升级/更新安装后闹钟可能会丢；
 *   3) root 强化设置（电池白名单、后台运行等）。
 * 这几步本来只在「手动点开 App」时做；补到这里以后，换台设备装上、更新完，
 * 不需要再另外用 adb/root 去改任何东西，App 自己会把状态摆好。
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent == null || intent.getAction() == null ? "" : intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(a)
                || "android.intent.action.QUICKBOOT_POWERON".equals(a);
        boolean repl = Intent.ACTION_MY_PACKAGE_REPLACED.equals(a);

        try {
            WalletSwitch.write(context, Prefs.autoRun(context));
        } catch (Throwable ignored) {
        }
        try {
            Scheduler.schedule(context);
        } catch (Throwable ignored) {
        }
        try {
            RunLauncher.hardenWithRoot(context);
        } catch (Throwable ignored) {
        }

        if (boot) HookLog.log(context, "开机完成，已重设自动运行闹钟");
        else if (repl) HookLog.log(context, "安装/更新完成，已重设开关/闹钟/root 强化");
        else HookLog.log(context, "已重设闹钟并执行 root 强化");
    }
}