package com.newv.miwalletauto;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.WebView;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 小米钱包“玩家视界”自动化 - Xposed 入口（legacy API，兼容性最好）。
 * 职责：给页面挂 JS 桥 + 周期注入 agent.js。
 */
public class HookEntry implements IXposedHookLoadPackage {

    static final String TAG = "MWAuto";
    static final String PKG = "com.mipay.wallet";
    static final String MODULE_PKG = "com.newv.miwalletauto";
    private static volatile String sAgentJs = null;
    private static volatile Context sCtx = null;
    static volatile String sProcessName = PKG;

    private static final Map<WebView, Boolean> ATTACHED =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** 最近一次被注入的真实活动页 WebView（触摸注入要用它，隐藏 WebView 那个是 null） */
    private static volatile WebView sLastRealWv = null;

    static WebView lastRealWebView() {
        return sLastRealWv;
    }

    static void log(String msg) {
        String s = msg == null ? "" : msg;
        Log.i(TAG, s);
        try {
            XposedBridge.log("[MWAuto] " + s);
        } catch (Throwable ignored) {
        }
    }

    /** 通过 ActivityThread 拿宿主 App 的 Context。 */
    static Context appContext() {
        if (sCtx != null) return sCtx;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) sCtx = (Context) app;
        } catch (Throwable ignored) {
        }
        return sCtx;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!PKG.equals(lpparam.packageName)) return;
        sProcessName = lpparam.processName == null ? PKG : lpparam.processName;
        log("module loaded in " + lpparam.packageName + " process=" + lpparam.processName);

        // 主进程启动后，静默拉起隐藏 WebView 跑任务
        if (PKG.equals(sProcessName)) {
            try {
                XposedHelpers.findAndHookMethod(android.app.Application.class, "onCreate",
                        new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    Context c = (Context) param.thisObject;
                                    sCtx = c;
                                    log("app onCreate, silent init");
                                    // 给模块 App 留个「我在这里」的记号，界面上用来判断有没有生效
                                    try {
                                        java.io.File hb = new java.io.File(c.getFilesDir(), "mwa_hb");
                                        java.io.FileOutputStream fo = new java.io.FileOutputStream(hb);
                                        fo.write((System.currentTimeMillis() + " v" + 1).getBytes());
                                        fo.close();
                                    } catch (Throwable ignored) {
                                    }
                                    SilentRunner.ensureInit(c);
                                } catch (Throwable t) {
                                    log("app onCreate inner fail: " + t);
                                }
                            }
                        });
                log("hooked Application.onCreate");
            } catch (Throwable t) {
                log("hook Application.onCreate fail: " + t);
            }
        }

        try {
            XposedHelpers.findAndHookMethod(WebView.class, "loadUrl", String.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        WebView wv = (WebView) param.thisObject;
                        log("loadUrl: " + param.args[0]);
                        if (wv != SilentRunner.sWv) sLastRealWv = wv;
                        // 记录真实钱包 WebView 的 UA，供隐藏 WebView 对齐
                        try {
                            if (SilentRunner.sWv != wv) {
                                String ua = wv.getSettings().getUserAgentString();
                                if (ua != null && SilentRunner.sWalletUa == null) {
                                    SilentRunner.sWalletUa = ua;
                                    log("wallet ua captured: " + ua);
                                    // 落盘，冷启动时用
                                    try {
                                        wv.getContext().getSharedPreferences("mwa_module", 0)
                                                .edit().putString("ua", ua).apply();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        ensureAttached(wv);
                        wv.postDelayed(() -> injectOnce(wv), 600);
                    } catch (Throwable t) {
                        log("loadUrl hook inner fail: " + t);
                    }
                }
            });
            log("hooked loadUrl");
        } catch (Throwable t) {
            log("hook loadUrl fail: " + t);
        }

        // 记录钱包给网页注册的所有原生接口，用于把隐藏 WebView 补齐
        try {
            XposedHelpers.findAndHookMethod(WebView.class, "addJavascriptInterface",
                    Object.class, String.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object obj = param.args[0];
                                boolean silent = (param.thisObject == SilentRunner.sWv);
                                log("JSIF name=" + param.args[1] + " cls="
                                        + (obj == null ? "null" : obj.getClass().getName())
                                        + " silent=" + silent);
                                if (!silent && obj != null && param.args[1] != null) {
                                    synchronized (SilentRunner.sIfaces) {
                                        SilentRunner.sIfaces.put(String.valueOf(param.args[1]), obj);
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            log("hooked addJavascriptInterface");
        } catch (Throwable t) {
            log("hook addJavascriptInterface fail: " + t);
        }

        // 抓活动页容器 Activity 的启动参数（用于冷启动时自己拉起、且不点亮屏幕）
        try {
            XposedHelpers.findAndHookMethod(android.content.ContextWrapper.class, "startActivity",
                    android.content.Intent.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                android.content.Intent it = (android.content.Intent) param.args[0];
                                String s = String.valueOf(it);
                                if (s.contains("Linkable") || s.contains("videoActivity")) {
                                    log("INTENT " + s);
                                    try {
                                        android.os.Bundle b = it.getExtras();
                                        if (b != null) {
                                            for (String k : b.keySet()) {
                                                log("  extra " + k + "=" + b.get(k));
                                            }
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                    log("  flags=" + it.getFlags());
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            log("hooked startActivity(intent)");
        } catch (Throwable t) {
            log("hook startActivity fail: " + t);
        }

        try {
            XposedHelpers.findAndHookMethod(
                    XposedHelpers.findClass("com.xiaomi.jr.scaffold.LinkableActivity", lpparam.classLoader),
                    "onCreate", android.os.Bundle.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                android.app.Activity a = (android.app.Activity) param.thisObject;
                                android.content.Intent it = a.getIntent();
                                log("LINKABLE onCreate " + it);
                                android.os.Bundle b = it == null ? null : it.getExtras();
                                if (b != null) {
                                    for (String k : b.keySet()) {
                                        log("  extra " + k + "=" + b.get(k));
                                    }
                                }
                                if (it != null) log("  data=" + it.getDataString() + " flags=" + it.getFlags());
                                boolean warm = b != null && b.getBoolean("mwa_warm", false);
                                if (!warm) return;
                                log("LINKABLE warm mode: hidden, no screen-on");
                                SilentRunner.sWarmAt = System.currentTimeMillis();
                                // 系统定时任务拉起的（mwa_auto）：今天已经领过就直接关掉，不重复跑
                                if (b.getBoolean("mwa_auto", false)) {
                                    String day = a.getSharedPreferences("mwa_module", 0)
                                            .getString("last_day", "");
                                    String today = new java.text.SimpleDateFormat("yyyy-MM-dd",
                                            java.util.Locale.CHINA).format(new java.util.Date());
                                    if (today.equals(day)) {
                                        log("warm auto skip: already done today");
                                        final android.app.Activity fa = a;
                                        new android.os.Handler(android.os.Looper.getMainLooper())
                                                .post(fa::finish);
                                        return;
                                    }
                                }
                                a.setShowWhenLocked(false);
                                a.setTurnScreenOn(false);
                                try {
                                    a.setFinishOnTouchOutside(false);
                                    android.view.Window w = a.getWindow();
                                    if (w != null) {
                                        w.setDimAmount(0f);
                                        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                                | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
                                    }
                                } catch (Throwable ignored) {
                                }
                                // 兜底：万一 agent 没跑起来，90 秒后自己关掉
                                final android.os.Handler h = new android.os.Handler(
                                        android.os.Looper.getMainLooper());
                                h.postDelayed(a::finish, 90000L);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            log("hooked LinkableActivity.onCreate");
        } catch (Throwable t) {
            log("hook LinkableActivity fail: " + t);
        }

        try {
            XposedHelpers.findAndHookMethod(WebView.class, "loadDataWithBaseURL",
                    String.class, String.class, String.class, String.class, String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                ensureAttached((WebView) param.thisObject);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            log("hooked loadDataWithBaseURL");
        } catch (Throwable t) {
            log("hook loadDataWithBaseURL fail: " + t);
        }
    }

    private void ensureAttached(WebView wv) {
        if (wv == null) return;
        if (ATTACHED.put(wv, Boolean.TRUE) != null) return;
        try {
            wv.addJavascriptInterface(new JsBridge(), "mwAuto");
            log("bridge attached");
        } catch (Throwable t) {
            log("addJavascriptInterface fail: " + t);
        }
        injectOnce(wv);
        final Handler h = new Handler(Looper.getMainLooper());
        Runnable r = new Runnable() {
            @Override
            public void run() {
                try {
                    injectOnce(wv);
                    h.postDelayed(this, 1000);
                } catch (Throwable ignored) {
                }
            }
        };
        h.postDelayed(r, 1000);
    }

    private void injectOnce(WebView wv) {
        try {
            // 总开关关掉时，用户自己打开玩家视界就不再自动动手；只有静默执行器自己的页面照常跑
            if (wv != SilentRunner.sWv && !autoRunOn()) return;
            String js = agentJs();
            if (js != null) wv.evaluateJavascript(js, null);
        } catch (Throwable ignored) {
        }
    }

    /** 读取「自动执行」总开关与设定的开始时间：由本模块 App 用 root 写到钱包私有目录。
     *  文件内容形如 on 08:00 / off 00:05。缓存 2 秒。 */
    private static long sSwitchAt = 0;
    private static boolean sSwitchVal = true;
    private static int sSwitchHour = 8;
    private static int sSwitchMin = 0;

    static boolean autoRunOn() {
        reloadSwitch();
        return sSwitchVal;
    }

    static int autoHour() {
        reloadSwitch();
        return sSwitchHour;
    }

    static int autoMinute() {
        reloadSwitch();
        return sSwitchMin;
    }

    private static void reloadSwitch() {
        long t = System.currentTimeMillis();
        if (t - sSwitchAt < 2000) return;
        sSwitchAt = t;
        try {
            Context ctx = appContext();
            if (ctx == null) return;
            java.io.File f = new java.io.File(ctx.getFilesDir(), "mwa_switch");
            if (!f.exists()) {
                sSwitchVal = true;
                if (sSwitchLogged != 1) { sSwitchLogged = 1; log("switch file missing, treat as on"); }
                return;
            }
            byte[] b = new byte[(int) Math.min(32, f.length())];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            String s = (n > 0 ? new String(b, 0, n) : "on").trim();
            sSwitchVal = !s.toLowerCase().contains("off");
            // 时间部分
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(\\d{1,2}):(\\d{2})").matcher(s);
            if (m.find()) {
                try {
                    int h = Integer.parseInt(m.group(1));
                    int mi = Integer.parseInt(m.group(2));
                    if (h >= 0 && h < 24 && mi >= 0 && mi < 60) {
                        sSwitchHour = h;
                        sSwitchMin = mi;
                    }
                } catch (Throwable ignored) {
                }
            }
            int tag = sSwitchVal ? 1 : 2;
            if (sSwitchLogged != tag) {
                sSwitchLogged = tag;
                log("switch read [" + s + "] -> " + (sSwitchVal ? "on" : "off")
                        + " " + sSwitchHour + ":" + sSwitchMin + " at " + f.getAbsolutePath());
            }
        } catch (Throwable t2) {
            sSwitchVal = true;
            if (sSwitchLogged != 3) { sSwitchLogged = 3; log("switch read fail: " + t2); }
        }
    }

    private static int sSwitchLogged = 0;

    private String agentJs() {
        if (sAgentJs != null) return sAgentJs;
        try {
            Context ctx = appContext();
            if (ctx == null) return null;
            // 注意：本类运行在小米钱包进程里，ctx.getAssets() 是钱包的；
            // 必须拿到「本模块」的 Context 才能读到 agent.js。
            Context self = null;
            try {
                self = ctx.createPackageContext(MODULE_PKG, 0);
            } catch (Throwable t) {
                log("createPackageContext fail: " + t);
            }
            InputStream is = (self != null ? self : ctx).getAssets().open("agent.js");
            byte[] buf = new byte[Math.max(is.available(), 4096)];
            int off = 0, n;
            while ((n = is.read(buf, off, buf.length - off)) > 0) {
                off += n;
                if (off == buf.length) {
                    byte[] nb = new byte[buf.length * 2];
                    System.arraycopy(buf, 0, nb, 0, off);
                    buf = nb;
                }
            }
            is.close();
            sAgentJs = new String(buf, 0, off, StandardCharsets.UTF_8);
            return sAgentJs;
        } catch (Throwable t) {
            log("read agent.js fail: " + t);
            return null;
        }
    }
}