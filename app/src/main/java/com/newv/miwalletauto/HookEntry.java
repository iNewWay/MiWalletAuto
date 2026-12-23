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

    /** 跑任务时在活动页上面另开的浏览页（漫画页 noAdFallback）实例。
     *  JsBridge.closeBrowse() 用它把这张子页面关掉，回到下面等着的活动页。 */
    static volatile java.lang.ref.WeakReference<android.app.Activity> sChildActivity = null;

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
                                // 点「看10秒 领会员」后，钱包还会另开一个新的 LinkableActivity 实例来加载浏览页
                                // （.../videoActivity/noAdFallback），它的 Intent 里没有 mwa_warm。
                                // 这种子页面如果不管，会被锁屏压在底下（onStop + 不可见），流程就卡死在这一步。
                                // 所以只要还在跑任务的这段时间里（warm 拉起后 20 分钟内 / 正在跑），
                                // 所有 LinkableActivity 实例一律挂到锁屏之上。
                                boolean inRun = !warm && (SilentRunner.sRunning
                                        || (SilentRunner.sWarmAt > 0
                                        && System.currentTimeMillis() - SilentRunner.sWarmAt < 20 * 60 * 1000L));
                                if (!warm && !inRun) return;
                                if (warm) {
                                    SilentRunner.sWarmAt = System.currentTimeMillis();
                                    log("LINKABLE warm mode: 显示在锁屏之上跑");
                                } else {
                                    log("LINKABLE 子页面（浏览页）：也挂到锁屏之上跑");
                                    sChildActivity = new java.lang.ref.WeakReference<>(a);
                                }
                                showOnLockScreen(a);
                                // 兜底：warm 的活动页万一 agent 没跑起来，8 分钟后自己关掉
                                if (warm) {
                                    final android.os.Handler h = new android.os.Handler(
                                            android.os.Looper.getMainLooper());
                                    h.postDelayed(a::finish, 480000L);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            log("hooked LinkableActivity.onCreate");
        } catch (Throwable t) {
            log("hook LinkableActivity fail: " + t);
        }

        // 活动页已经在的时候再 am start，系统会把 Intent 交给已有实例（走 onNewIntent），
        // 不会走 onCreate —— 这时候也要把 warm 补上，不然页面还是被锁在下面。
        // 注意：LinkableActivity 自己没声明 onNewIntent（是继承来的），得沿父类链找。
        try {
            Class<?> ac = XposedHelpers.findClass("com.xiaomi.jr.scaffold.LinkableActivity", lpparam.classLoader);
            XC_MethodHook onNewIntentHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        android.app.Activity a = (android.app.Activity) param.thisObject;
                        android.content.Intent it = (android.content.Intent) param.args[0];
                        if (it == null) return;
                        android.os.Bundle b = it.getExtras();
                        boolean warm = b != null && b.getBoolean("mwa_warm", false);
                        if (!warm) return;
                        log("LINKABLE onNewIntent warm：复用已有实例，补挂到锁屏之上");
                        SilentRunner.sWarmAt = System.currentTimeMillis();
                        showOnLockScreen(a);
                    } catch (Throwable ignored) {
                    }
                }
            };
            boolean hooked = false;
            for (Class<?> k = ac; k != null && k != Object.class; k = k.getSuperclass()) {
                try {
                    XposedHelpers.findAndHookMethod(k, "onNewIntent", android.content.Intent.class, onNewIntentHook);
                    hooked = true;
                    log("hooked LinkableActivity.onNewIntent @ " + k.getName());
                    break;
                } catch (Throwable ignored) {
                }
            }
            if (!hooked) log("hook LinkableActivity.onNewIntent fail: not found in hierarchy");
        } catch (Throwable t) {
            log("hook LinkableActivity.onNewIntent fail: " + t);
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

    /** 让活动页直接显示在锁屏之上（亮屏 + 盖在锁屏上），亮度压到最暗别半夜晃眼。
     *  手机半夜停在图案锁屏上，root 也解不开，后台窗口永远「不可见」；
     *  挂到锁屏之上以后页面就是真的可见，能正常跑完；跑完 Activity 退出，锁屏照旧。 */
    static void showOnLockScreen(final android.app.Activity a) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                a.setShowWhenLocked(true);
                a.setTurnScreenOn(true);
                android.view.Window w = a.getWindow();
                if (w != null) {
                    w.setDimAmount(0f);
                    w.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                            | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    android.view.WindowManager.LayoutParams lp = w.getAttributes();
                    lp.screenBrightness = 0.02f;   // 压到最暗，别半夜晃眼
                    w.setAttributes(lp);
                }
                log("LINKABLE 已挂到锁屏之上，亮度压到最暗");
            } catch (Throwable t) {
                log("LINKABLE 挂锁屏失败: " + t);
            }
        });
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