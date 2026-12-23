package com.newv.miwalletauto;

import android.webkit.JavascriptInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** 注入到网页里的 JS 与本模块通信的桥。 */
public class JsBridge {

    /** 调试用：把页面结构落到文件，方便外部查看真实 DOM */
    @JavascriptInterface
    public void dump(String text) {
        try {
            File f = new File(HookEntry.appContext().getFilesDir(), "mwa_dom.txt");
            try (FileOutputStream o = new FileOutputStream(f, true)) {
                o.write(text.getBytes(StandardCharsets.UTF_8));
                o.write("\n".getBytes(StandardCharsets.UTF_8));
                o.getFD().sync();
            }
        } catch (Throwable t) {
            HookEntry.log("dump failed: " + t);
        }
    }

    @JavascriptInterface
    public void log(String msg) {
        HookEntry.log(msg);
    }

    /** 抓包（XHR / fetch 的请求与响应） */
    @JavascriptInterface
    public void capture(String json) {
        Capture.write(json);
    }

    /** 一次运行结束的回调：ok / timeout / fail */
    @JavascriptInterface
    public void done(String result, String detail) {
        HookEntry.log("DONE " + result + " " + detail);
        int r = "ok".equals(result) ? 1 : ("timeout".equals(result) ? 0 : 2);
        String cap = Capture.exportToDownloads();
        String full = (detail == null ? "" : detail)
                + (cap != null ? "｜抓包已存到 " + cap : "");
        // 先落在钱包自己的 files 里：App 端会用 root 主动来取，
        // 后台广播经常被系统丢掉，这条路更稳。
        writeResultFile(r, full);
        RunState.reportFromModule(r, full);
        SilentRunner.onRunFinished();
    }

    private void writeResultFile(int r, String detail) {
        try {
            java.io.File f = new java.io.File(HookEntry.appContext().getFilesDir(), "mwa_result.txt");
            String b64 = android.util.Base64.encodeToString(
                    (detail == null ? "" : detail).getBytes(StandardCharsets.UTF_8),
                    android.util.Base64.NO_WRAP);
            String txt = System.currentTimeMillis() + "\n" + r + "\n" + b64 + "\n";
            try (FileOutputStream o = new FileOutputStream(f, false)) {
                o.write(txt.getBytes(StandardCharsets.UTF_8));
                o.getFD().sync();
            }
            try {
                f.setReadable(true, false);
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            HookEntry.log("write result file fail: " + t);
        }
    }

    @JavascriptInterface
    public void progress(String msg) {
        HookEntry.log("PROGRESS " + msg);
        RunState.reportProgress(msg);
    }

    /** 账户当前可用时长（天），来自活动页的余额接口 */
    @JavascriptInterface
    public void balance(double days) {
        HookEntry.log("BALANCE " + days);
        RunState.reportBalance(days);
    }

    /** 页面上按 CSS 坐标点一下（真实触摸，用于唤起激励视频这类只认真实手势的按钮） */
    @JavascriptInterface
    public void tap(float x, float y) {
        SilentRunner.tapAt(x, y);
        SilentRunner.requestSystemTap(x, y);
    }

    /**
     * 页面被锁屏/别的界面挡住时，请求亮屏解锁并把活动页抢回前台。
     *
     * 这件事必须由我们自己的 App 进程去做：钱包进程里调 su 会失败，
     * 所以这里只发一条广播，交给 RunService 用 root 执行。
     */
    @JavascriptInterface
    public void regrab(boolean hard) {
        try {
            android.content.Context c = HookEntry.appContext();
            android.content.Intent i = new android.content.Intent("com.newv.miwalletauto.ACTION_REGRAB");
            i.setPackage("com.newv.miwalletauto");
            i.putExtra("hard", hard);
            c.sendBroadcast(i);
            HookEntry.log("regrab requested hard=" + hard);
        } catch (Throwable t) {
            HookEntry.log("regrab fail: " + t);
        }
    }

    /** 浏览页（漫画页）停留够时间后：把这张子页面关掉，回到下面等着的活动页 */
    @JavascriptInterface
    public void closeBrowse() {
        try {
            android.app.Activity a = HookEntry.sChildActivity == null ? null : HookEntry.sChildActivity.get();
            if (a == null) {
                HookEntry.log("closeBrowse: no subpage to close");
                return;
            }
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                try {
                    a.finish();
                    HookEntry.log("closeBrowse: 浏览页已关闭，回活动页");
                } catch (Throwable t) {
                    HookEntry.log("closeBrowse finish fail: " + t);
                }
            });
        } catch (Throwable t) {
            HookEntry.log("closeBrowse fail: " + t);
        }
    }

    /** 本次开奖领到多少（小时） */
    @JavascriptInterface
    public void claim(double hours) {
        HookEntry.log("CLAIM " + hours);
        RunState.reportClaim(hours);
    }
}