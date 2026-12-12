package com.newv.miwalletauto;

import android.app.AlarmManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * 环境自检：把「能不能稳定自动跑」的几项硬条件逐个查一遍。
 * 有 root 的项一条命令全查完；查不到的按「未通过」处理，界面上给一键修复。
 */
public class EnvCheck {

    public static class Item {
        public String key;      // 内部标识
        public String title;    // 标题
        public String desc;     // 没通过时怎么说
        public boolean ok;

        Item(String key, String title, String desc, boolean ok) {
            this.key = key;
            this.title = title;
            this.desc = desc;
            this.ok = ok;
        }
    }

    public interface Cb {
        void onResult(List<Item> items);
    }

    /** 最近一次自检里 root 是否可用，界面上「一键修复」要用 */
    public static volatile boolean hasRootCached = false;

    public static void run(Context c, Cb cb) {
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        new Thread(() -> {
            List<Item> out = new ArrayList<>();

            // 一次 root 拿全部系统侧状态
            String rootOut = "";
            boolean hasRoot = false;
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/su", "-c",
                        "echo \"UID:$(id -u)\";"
                                + "echo \"WL:$(dumpsys deviceidle whitelist | grep -c com.newv.miwalletauto)\";"
                                + "echo \"AUTO:$(appops get com.newv.miwalletauto 10008)\";"
                                + "echo \"BG:$(appops get com.newv.miwalletauto 10021)\";"
                                + "echo \"HB:$(nsenter -t 1 -m ls /data/data/com.mipay.wallet/files/mwa_hb 2>&1)\""});
                BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
                br.close();
                p.waitFor();
                rootOut = sb.toString();
                hasRoot = rootOut.contains("UID:0");
                hasRootCached = hasRoot;
            } catch (Throwable ignored) {
            }

            out.add(new Item("root", "Root 权限",
                    "模块要用 root 身份才能在不打扰你的情况下拉起钱包页面", hasRoot));

            // 模块是否真的注入过钱包（钱包进程写过心跳文件）
            String hb = field(rootOut, "HB");
            boolean injected = hb != null && hb.contains("mwa_hb");
            out.add(new Item("lsposed", "模块已生效",
                    "在 LSPosed 里启用本模块并勾选「小米钱包」，然后打开一次钱包", injected));

            boolean wl = "1".equals(field(rootOut, "WL"));
            out.add(new Item("battery", "电池白名单",
                    "不加白名单，系统半夜可能把它连同闹钟一起清掉", wl));

            boolean auto = String.valueOf(field(rootOut, "AUTO")).contains("allow");
            out.add(new Item("autostart", "自启动",
                    "不开自启动，重启后闹钟不会自己恢复", auto));

            boolean bg = String.valueOf(field(rootOut, "BG")).contains("allow");
            out.add(new Item("bgpopup", "后台弹出界面",
                    "这项管的是「后台能不能把钱包页面悄悄拉起来」", bg));

            boolean exact = true;
            try {
                if (Build.VERSION.SDK_INT >= 31) {
                    AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
                    exact = am != null && am.canScheduleExactAlarms();
                }
            } catch (Throwable ignored) {
                exact = false;
            }
            out.add(new Item("alarm", "精确闹钟",
                    "没有这个权限，8 点会被系统拖到很晚才执行", exact));

            boolean wallet = true;
            try {
                app.getPackageManager().getPackageInfo("com.mipay.wallet", 0);
            } catch (Throwable t) {
                wallet = false;
            }
            out.add(new Item("wallet", "已安装小米钱包",
                    "本模块依赖小米钱包里的「玩家视界」活动", wallet));

            cb.onResult(out);
            StringBuilder dbg = new StringBuilder("env: ");
            for (Item i : out) dbg.append(i.key).append('=').append(i.ok).append(' ');
            HookLog.log(app, dbg.toString());
        }).start();
    }

    private static String field(String s, String key) {
        if (s == null) return null;
        for (String line : s.split("\n")) {
            if (line.startsWith(key + ":")) return line.substring(key.length() + 1).trim();
        }
        return null;
    }
}