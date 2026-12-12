package com.newv.miwalletauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 自检用：收到 com.newv.miwalletauto.TEST_LAUNCH 时，走一遍「从 App 身份拉起活动页容器」的路径，
 * 用来确认外部启动是否被系统拦截。也方便以后排查。
 */
public class TestReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String what = i == null ? "" : i.getStringExtra("what");
        Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        if ("launch".equals(what)) {
            RunLauncher.openWalletUi(app);
        } else if ("start".equals(what)) {
            RunLauncher.launch(app, true);
        } else if ("autorun".equals(what)) {
            // 外部直接开/关「自动领会员」总开关（调试、自动化都用得上）
            boolean on = i.getBooleanExtra("on", true);
            Prefs.setAutoRun(app, on);
            WalletSwitch.write(app, on);
            if (on) Scheduler.schedule(app);
            else Scheduler.cancel(app);
            HookLog.log(app, "广播设置总开关=" + on);
        } else {
            HookLog.log(app, "自检：收到 " + (i == null ? "null" : i.getAction()));
        }
    }
}