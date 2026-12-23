package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 自检用：收到 com.newv.miwalletauto.TEST_LAUNCH 时走对应路径，方便排查。
 */
public class TestReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String what = i == null ? "" : i.getStringExtra("what");
        Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        if ("launch".equals(what)) {
            RunLauncher.openWalletUi(app);
        } else if ("start".equals(what)) {
            // 和定时路径完全一致：起保活服务再跑，避免广播一结束进程就被回收
            try {
                Intent si = new Intent(app, RunService.class);
                si.putExtra("force", true);
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(si);
                else app.startService(si);
            } catch (Throwable t) {
                HookLog.log(app, "测试保活服务起不来，改为直接执行");
                RunLauncher.launch(app, true);
            }
        } else if ("autorun".equals(what)) {
            // 外部直接开/关「自动领会员」总开关（调试、自动化都用得上）
            boolean on = i.getBooleanExtra("on", true);
            Prefs.setAutoRun(app, on);
            Prefs.setAutoEnabled(app, on);   // 闹钟到点看的是它，少写这一行定了时也不会跑
            WalletSwitch.write(app, on);
            if (on) Scheduler.schedule(app);
            else Scheduler.cancel(app);
            HookLog.log(app, "广播设置总开关=" + on);
        } else {
            HookLog.log(app, "自检：收到 " + (i == null ? "null" : i.getAction()));
        }
    }
}