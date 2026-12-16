package com.newv.miwalletauto;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int BG = Color.parseColor("#F6F6F8");
    private static final int CARD = Color.WHITE;
    private static final int TEXT = Color.parseColor("#17181C");
    private static final int TEXT2 = Color.parseColor("#6E727C");
    private static final int TEXT3 = Color.parseColor("#A3A7B0");
    private static final int LINE = Color.parseColor("#EFEFF2");
    private static final int ORANGE = Color.parseColor("#FF6A2C");
    private static final int GREEN = Color.parseColor("#0E9F6E");
    private static final int GREEN_BG = Color.parseColor("#E7F7F0");
    private static final int AMBER = Color.parseColor("#B4590D");
    private static final int AMBER_BG = Color.parseColor("#FFF1E2");

    private TextView badge;
    private TextView heroTitle;
    private TextView heroSub;
    private TextView heroDetail;
    private LinearLayout heroCard;
    private TextView runBtn;
    private TextView swBtn;
    private TextView tvNext;
    private TextView tvTime;
    private TextView tvWarn;
    private TextView tvFoot;
    private TextView envBadge;
    private TextView tvEnvTip;
    private LinearLayout envBody;
    private TextView histSum;
    private LinearLayout histBody;
    private TextView tvBalance;
    private TextView tvBalanceSub;
    private TextView tvTarget;

    private BroadcastReceiver doneReceiver;
    private BroadcastReceiver progressReceiver;
    private boolean running;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().setStatusBarColor(BG);
            getWindow().setNavigationBarColor(BG);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        } catch (Throwable ignored) {}
        setContentView(buildUi());
        WalletSwitch.write(this, Prefs.autoRun(this));
        Scheduler.schedule(this);
        RunLauncher.hardenWithRoot(this);
        Notify.ensureChannel(this);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1201);
            }
        } catch (Throwable ignored) {}
        handleIntent(getIntent());

        doneReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int r = intent.getIntExtra("result", 0);
                String d = intent.getStringExtra("detail");
                Prefs.markRun(context, r, d);
                setRunning(false);
                refresh();
                if (d != null && !d.isEmpty()) Toast.makeText(MainActivity.this, d, Toast.LENGTH_LONG).show();
            }
        };
        progressReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String m = intent.getStringExtra("msg");
                if (!running || m == null || m.isEmpty()) return;
                heroDetail.setText(m);
            }
        };
        IntentFilter f = new IntentFilter(RunState.ACTION_DONE);
        IntentFilter f2 = new IntentFilter(RunState.ACTION_PROGRESS);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(doneReceiver, f, Context.RECEIVER_EXPORTED);
            registerReceiver(progressReceiver, f2, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(doneReceiver, f);
            registerReceiver(progressReceiver, f2);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("autorun", false)) doAutorun();
        if (intent.getBooleanExtra("openExchange", false)) {
            intent.removeExtra("openExchange");
            setIntent(intent);
            toast("正在打开兑换会员…");
            RunLauncher.openExchangeVisible(this);
        }
        if (intent.getBooleanExtra("installroot", false)) {
            new Thread(() -> {
                String err = RootScheduler.install(MainActivity.this);
                if (err == null) Prefs.setRootTimer(MainActivity.this, true);
                final String e = err;
                runOnUiThread(() -> {
                    Toast.makeText(this, e == null ? "系统级定时已启用" : e, Toast.LENGTH_LONG).show();
                    refresh();
                });
            }).start();
        }
    }

    private void doAutorun() {
        android.util.Log.e("MWApp", "doAutorun");
        Prefs.setManualPending(this, true);
        setRunning(true);
        RunLauncher.launch(this, true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(doneReceiver); } catch (Throwable ignored) {}
        try { unregisterReceiver(progressReceiver); } catch (Throwable ignored) {}
    }

    // ---------------- 状态刷新 ----------------

    /** 读模块侧落下的结果文件（广播丢失时的兜底），更新界面状态。
     *  后台被系统冻结时广播会丢，所以先让 root 把钱包进程写的结果搬过来。 */
    private void applyPendingResult() {
        SuCopy.pull(this, "/data/data/com.mipay.wallet/files/mwa_result.txt", "last_result.txt");
        try {
            java.io.File f = new java.io.File(getFilesDir(), "last_result.txt");
            if (!f.exists()) return;
            java.util.List<String> lines = java.nio.file.Files.readAllLines(f.toPath());
            if (lines.size() < 3) return;
            long at = Long.parseLong(lines.get(0).trim());
            int result = Integer.parseInt(lines.get(1).trim());
            String detail = new String(android.util.Base64.decode(lines.get(2).trim(),
                    android.util.Base64.NO_WRAP), "UTF-8");
            if (at <= Prefs.lastRunAt(this)) return;
            Prefs.markRun(this, result, detail);
            HookLog.log(this, "已读到钱包结果 result=" + result + " detail=" + detail);
            if (result == 1) Prefs.markSuccess(this, detail);
        } catch (Throwable ignored) {
        }
    }

    /** 总开关点一下：开/关自动领。关掉时连定时闹钟一起停。 */
    private void toggleAuto() {
        boolean on = !Prefs.autoRun(this);
        Prefs.setAutoRun(this, on);
        Prefs.setAutoEnabled(this, on);
        WalletSwitch.write(this, on);
        if (on) {
            Scheduler.schedule(this);
            Toast.makeText(this, "已打开：进玩家视界自动领，每天也会定时领", Toast.LENGTH_SHORT).show();
        } else {
            Scheduler.cancel(this);
            Toast.makeText(this, "已关闭：进玩家视界也不会再自动动手", Toast.LENGTH_SHORT).show();
        }
        refresh();
    }

    /** 按当前开关状态刷新按钮外观。 */
    private void styleSwBtn() {
        if (swBtn == null) return;
        boolean on = Prefs.autoRun(this);
        swBtn.setText(on ? "已开启" : "已关闭");
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(dp(20));
        g.setColor(on ? 0xFFFFE2D2 : 0xFFE8EAF0);
        swBtn.setBackground(g);
        swBtn.setTextColor(on ? ORANGE : Color.parseColor("#7C8290"));
    }

    private void refresh() {
        applyPendingResult();
        boolean runOn = Prefs.autoRun(this);
        boolean done = Prefs.doneToday(this);
        int h = Prefs.autoHour(this), m = Prefs.autoMinute(this);
        String hhmm = String.format(Locale.CHINA, "%02d:%02d", h, m);

        long last = Prefs.lastRunAt(this);
        String when = "";
        if (last > 0) {
            when = new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(new Date(last));
        }

        // 总开关
        styleSwBtn();

        if (!runOn) {
            badge.setText("已暂停");
            tintPill(badge, AMBER_BG, AMBER);
            heroTitle.setText("自动领已关掉");
            heroSub.setText("进玩家视界也不会动手，想领就点「现在领一次」");
        } else if (done) {
            badge.setText("今天已完成");
            tintPill(badge, GREEN_BG, GREEN);
            heroTitle.setText("会员时长已经领好了");
            heroSub.setText(when.isEmpty() ? "明天 " + hhmm + " 再来" : when + " 领到 · 明天 " + hhmm + " 再来");
        } else {
            badge.setText("还没跑");
            tintPill(badge, AMBER_BG, AMBER);
            heroTitle.setText("今天还没领");
            heroSub.setText(when.isEmpty() ? "每天 " + hhmm + " 自动开始" : "上次 " + when + " · 每天 " + hhmm + " 自动开始");
        }

        String detail = cleanDetail(Prefs.lastDetail(this));
        // 已经完成时，状态副标题就说清楚了，去掉重复的那句
        if (done && runOn) {
            detail = detail.replaceFirst("^今天的?会员时长[已]?经?领好[了，,。\\s]*", "")
                    .replaceFirst("^今日会员时长已领[满好][，,。\\s]*", "")
                    .replaceFirst("^(明天这个点再来|明天再来|明天见)[。！!，,\\s]*", "");
            if (detail.matches("^[\\s。，,、·]*$")) detail = "";
        }
        if (!running) heroDetail.setText(detail);
        boolean showDetail = !detail.isEmpty() || running;
        if (!runOn && !running) showDetail = false;
        heroDetail.setVisibility(showDetail ? View.VISIBLE : View.GONE);

        // 下一次自动时间（点一下能改）
        tvTime.setText(hhmm);
        if (!runOn) {
            tvNext.setText("每天自动领已关 ›");
            tvNext.setTextColor(TEXT3);
            tvNext.setAlpha(0.75f);
        } else {
            tvNext.setText("每天 " + hhmm + " 自动开始 · 点这里改时间 ›");
            tvNext.setTextColor(ORANGE);
            tvNext.setAlpha(1f);
        }

        runBtn.setText(running ? "正在领…" : "现在领一次");
        runBtn.setAlpha(running ? 0.5f : 1f);
        runBtn.setEnabled(!running);

        boolean canOverlay = android.os.Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
        if (!canOverlay) {
            tvWarn.setText("还差「显示在其他应用上层」权限 →");
        }
        tvWarn.setVisibility(canOverlay ? View.GONE : View.VISIBLE);

        tvFoot.setText("运行记录保存在「下载/MiWalletAuto」");

        renderEnv();
        renderHistory();
    }

    // ---------------- 领取记录 / 目标提醒 ----------------

    private void renderHistory() {
        if (histBody == null) return;

        // 账户当前时长
        double bal = Prefs.balance(this);
        tvBalance.setText(bal > 0 ? History.fmtDays(bal) : "—");
        long balAt = Prefs.balanceAt(this);
        if (balAt <= 0) balAt = Prefs.lastRunAt(this);
        if (bal <= 0) {
            tvBalanceSub.setText("还没读到，跑一次就有");
        } else if (balAt > 0) {
            String t = new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(new Date(balAt));
            tvBalanceSub.setText("更新于 " + t);
        } else {
            tvBalanceSub.setText("");
        }

        histBody.removeAllViews();
        java.util.List<History.Rec> list = History.last30(this);
        double sum = 0;
        for (History.Rec r : list) sum += Math.max(0, r.claim);
        histSum.setText(list.isEmpty() ? "" : "共 " + History.fmtDays(sum));

        double target = Prefs.targetDays(this);
        tvTarget.setText(target > 0 ? History.fmtDays(target) : "未设置");

        if (list.isEmpty()) {
            TextView t = text("还没有记录。跑一次之后，这里会按天列出每天领到多少。", 13, TEXT2, false);
            t.setLineSpacing(dp(3), 1f);
            t.setPadding(dp(18), dp(6), dp(18), dp(16));
            histBody.addView(t);
            return;
        }
        for (int i = list.size() - 1; i >= 0; i--) {
            History.Rec r = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), dp(11), dp(18), dp(11));
            TextView d = text(History.dayLabel(r.date), 14, TEXT, false);
            d.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(d);
            String add = r.claim > 0 ? "+" + History.fmtDays(r.claim) : "没领到";
            row.addView(text(add, 14, r.claim > 0 ? GREEN : TEXT3, true));
            histBody.addView(row);
            if (i > 0) histBody.addView(divider());
        }
        TextView foot = text("记录保留最近一个月", 11, TEXT3, false);
        foot.setPadding(dp(18), dp(10), dp(18), dp(14));
        histBody.addView(foot);
    }

    private void showTargetDialog() {
        final android.widget.EditText input = new android.widget.EditText(this);
        double cur = Prefs.targetDays(this);
        if (cur > 0) input.setText(String.valueOf(cur));
        input.setHint("例如 100，填 0 表示不提醒");
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setPadding(dp(20), dp(12), dp(20), dp(12));

        new android.app.AlertDialog.Builder(this)
                .setTitle("攒到多少天提醒我")
                .setMessage("账户里的会员时长达到这个天数时发一条通知；点通知直接跳到兑换会员。")
                .setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    double v = 0;
                    try {
                        v = Double.parseDouble(input.getText().toString().trim());
                    } catch (Throwable ignored) {
                    }
                    if (v < 0) v = 0;
                    Prefs.setTargetDays(this, v);
                    Prefs.setTargetNotifiedDay(this, "");
                    if (v > 0) {
                        double bal = Prefs.balance(this);
                        if (bal >= v) {
                            Notify.targetReached(this, bal, v);
                            Prefs.setTargetNotifiedDay(this, Prefs.today());
                        }
                        toast("已设置：攒到 " + History.fmtDays(v) + " 提醒你");
                    } else {
                        toast("已关闭攒够提醒");
                    }
                    renderHistory();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- 环境检查 ----------------

    private void renderEnv() {
        if (envBody == null) return;
        EnvCheck.run(this, items -> runOnUiThread(() -> {
            if (envBody == null) return;
            envBody.removeAllViews();
            int okCount = 0;
            for (EnvCheck.Item it : items) if (it.ok) okCount++;
            boolean all = okCount == items.size();
            envBadge.setText(all ? "全部就绪" : okCount + "/" + items.size());
            envBadge.setTextColor(all ? GREEN : AMBER);
            envBadge.setBackground(round(all ? GREEN_BG : AMBER_BG, 100));
            envBadge.setPadding(dp(9), dp(3), dp(9), dp(3));
            if (tvEnvTip != null) tvEnvTip.setVisibility(all ? View.GONE : View.VISIBLE);

            // 全部通过时收成一行，别占着屏幕；点一下再看明细
            if (all && !envExpanded) {
                TextView t = text("✓  " + items.size() + " 项检查全部通过，点这里看明细", 13, GREEN, false);
                t.setPadding(dp(18), dp(4), dp(18), dp(14));
                t.setClickable(true);
                t.setOnClickListener(v -> {
                    envExpanded = true;
                    renderEnv();
                });
                envBody.addView(t);
                return;
            }

            for (int i = 0; i < items.size(); i++) {
                EnvCheck.Item it = items.get(i);
                envBody.addView(envRow(it));
                if (i != items.size() - 1) envBody.addView(divider());
            }
            if (all) {
                TextView fold = text("收起", 12, TEXT3, false);
                fold.setGravity(Gravity.CENTER);
                fold.setPadding(dp(18), dp(10), dp(18), dp(12));
                fold.setClickable(true);
                fold.setOnClickListener(v -> {
                    envExpanded = false;
                    renderEnv();
                });
                envBody.addView(fold);
            }
        }));
    }

    private boolean envExpanded = false;

    private View envRow(EnvCheck.Item it) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(11), dp(18), dp(11));

        TextView dot = text(it.ok ? "✓" : "!", 12, it.ok ? GREEN : AMBER, true);
        dot.setGravity(Gravity.CENTER);
        dot.setBackground(round(it.ok ? GREEN_BG : AMBER_BG, 100));
        row.addView(dot, new LinearLayout.LayoutParams(dp(22), dp(22)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, dp(10), 0);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(text(it.title, 15, TEXT, false));
        if (!it.ok) {
            TextView d = text(it.desc, 12, TEXT2, false);
            d.setLineSpacing(dp(2), 1f);
            d.setPadding(0, dp(3), 0, 0);
            texts.addView(d);
        }
        row.addView(texts);

        if (!it.ok) {
            TextView fix = text("去处理", 12, ORANGE, true);
            fix.setPadding(dp(11), dp(5), dp(11), dp(5));
            fix.setBackground(round(AMBER_BG, 100));
            fix.setOnClickListener(v -> fixItem(it));
            row.addView(fix);
        }
        return row;
    }

    private void fixItem(EnvCheck.Item it) {
        switch (it.key) {
            case "root":
                toast("去 SukiSU / 面具里给「钱包自动领会员」授权 root，回来这里会自动打勾");
                break;
            case "lsposed":
                toast("打开 LSPosed → 模块 → 勾上本模块，作用域勾「小米钱包」，然后打开一次钱包");
                break;
            case "battery":
            case "autostart":
            case "bgpopup":
                if (EnvCheck.hasRootCached) {
                    toast("正在用 root 设置…");
                    RunLauncher.hardenWithRoot(this);
                    ui.postDelayed(this::renderEnv, 1600);
                } else {
                    toast("这项需要 root，先给本应用授权 root");
                }
                break;
            case "alarm":
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                android.net.Uri.parse("package:" + getPackageName())));
                    }
                } catch (Throwable t) {
                    toast("去 设置 → 应用 → 特殊权限 → 闹钟和提醒 里允许本应用");
                }
                break;
            case "wallet":
                toast("先安装小米钱包，再来用这个模块");
                break;
            default:
                break;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // 结果里带着抓包路径这类技术细节，界面上剥掉
    private String cleanDetail(String d) {
        if (d == null) return "";
        String s = d.replaceAll("\\s*[|｜]\\s*抓包.*$", "");
        s = s.replaceAll("[，,]\\s*共\\s*\\d+\\s*个动作", "");
        s = s.replaceAll("^DONE\\s*", "");
        return s.trim();
    }

    private void setRunning(boolean r) {
        running = r;
        if (r) {
            runBtn.setText("正在领…");
            runBtn.setAlpha(0.5f);
            runBtn.setEnabled(false);
            ui.removeCallbacksAndMessages(null);
            ui.postDelayed(() -> { if (running) { setRunning(false); refresh(); } }, 120000);
        } else {
            ui.removeCallbacksAndMessages(null);
            refresh();
        }
    }

    /** 改每天的自动开始时间 */
    private void pickTime() {
        int h0 = Prefs.autoHour(this), m0 = Prefs.autoMinute(this);
        new android.app.TimePickerDialog(this, (tp, hh, mm) -> {
            Prefs.setAutoTime(this, hh, mm);
            WalletSwitch.write(this, Prefs.autoRun(this));
            if (Prefs.autoRun(this)) Scheduler.schedule(this);
            // root 常驻脚本里也写死了时间，改时间要同步刷一遍，不然两边对不上
            new Thread(() -> {
                try {
                    if (RootScheduler.installed()) RootScheduler.install(MainActivity.this);
                } catch (Throwable ignored) {
                }
            }).start();
            Toast.makeText(this, String.format(Locale.CHINA, "已改成每天 %02d:%02d 自动领", hh, mm),
                    Toast.LENGTH_SHORT).show();
            refresh();
        }, h0, m0, true).show();
    }

    /** 行点击的按压反馈 */
    private android.graphics.drawable.Drawable ripple() {
        try {
            return new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(Color.parseColor("#14000000")),
                    null, null);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- 组件工具 ----------------

    private int dp(int v) {
        return (int) (getResources().getDisplayMetrics().density * v);
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable heroBg() {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#FFF3E9"), Color.parseColor("#FFE3CD")});
        d.setCornerRadius(dp(24));
        return d;
    }

    private void tintPill(TextView tv, int bg, int fg) {
        tv.setBackground(round(bg, 100));
        tv.setTextColor(fg);
    }

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.leftMargin = dp(18);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 20));
        return c;
    }

    // ---------------- 界面 ----------------

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(24), dp(18), dp(28));

        // 系统把内容画到状态栏下面了，这里补回状态栏/导航栏高度
        final int padH = dp(18), padTop = dp(12);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0, bottom = 0;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets in = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                top = in.top; bottom = in.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(padH, padTop + top, padH, dp(24) + bottom);
            return insets;
        });

        // ---- 顶部：标题 + 总开关 ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout headTexts = new LinearLayout(this);
        headTexts.setOrientation(LinearLayout.VERTICAL);
        headTexts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView kicker = text("小米钱包 · 玩家视界", 12, TEXT3, false);
        kicker.setLetterSpacing(0.06f);
        headTexts.addView(kicker);
        TextView title = text("自动领会员", 28, TEXT, true);
        title.setPadding(0, dp(4), 0, 0);
        headTexts.addView(title);
        header.addView(headTexts);

        // 总开关：不用系统 Switch 了——在手机上它经常收不到点击（同一个界面上
// 「现在领一次」能点、它就点不动）。改成一个自己画的圆角按钮，点一下切换，
// 和「现在领一次」走同一套点击机制，稳定得多。
        swBtn = new TextView(this);
        swBtn.setTextSize(13);
        swBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        swBtn.setGravity(Gravity.CENTER);
        swBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
        swBtn.setOnClickListener(v -> toggleAuto());
        header.addView(swBtn);
        root.addView(header);

        // ---- 状态卡 ----
        heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setBackground(heroBg());
        heroCard.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.topMargin = dp(18);
        heroCard.setLayoutParams(heroLp);

        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);

        badge = text("", 12, AMBER, true);
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        badge.setBackground(round(AMBER_BG, 100));
        heroTop.addView(badge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View badgeSpacer = new View(this);
        badgeSpacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        heroTop.addView(badgeSpacer);

        runBtn = text("现在领一次", 13, ORANGE, true);
        runBtn.setGravity(Gravity.CENTER);
        GradientDrawable runBg = new GradientDrawable();
        runBg.setColor(Color.WHITE);
        runBg.setCornerRadius(dp(100));
        runBg.setStroke(dp(1), Color.parseColor("#FFCFB4"));
        runBtn.setBackground(runBg);
        runBtn.setPadding(dp(14), dp(7), dp(14), dp(7));
        runBtn.setOnClickListener(v -> {
            android.util.Log.e("MWApp", "runBtn clicked, running=" + running);
            Prefs.setManualPending(this, true);
            setRunning(true);
            RunLauncher.launch(this, true);
        });
        heroTop.addView(runBtn);
        heroCard.addView(heroTop);

        heroTitle = text("", 22, TEXT, true);
        heroTitle.setPadding(0, dp(14), 0, 0);
        heroCard.addView(heroTitle);

        heroSub = text("", 13, TEXT2, false);
        heroSub.setPadding(0, dp(5), 0, 0);
        heroCard.addView(heroSub);

        heroDetail = text("", 13, TEXT2, false);
        heroDetail.setPadding(0, dp(8), 0, 0);
        heroDetail.setLineSpacing(dp(3), 1f);
        heroDetail.setMaxLines(3);
        heroCard.addView(heroDetail);

        View heroLine = new View(this);
        heroLine.setBackgroundColor(Color.parseColor("#1FBF7B4A"));
        LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        hlLp.topMargin = dp(14);
        heroLine.setLayoutParams(hlLp);
        heroCard.addView(heroLine);

        tvTime = text("08:00", 13, ORANGE, true);
        tvNext = tvTime;
        tvNext.setPadding(0, dp(12), 0, 0);
        tvNext.setClickable(true);
        tvNext.setOnClickListener(v -> pickTime());
        heroCard.addView(tvNext);

        root.addView(heroCard);

        // ---- 账户时长 + 近一个月领取 + 攒够提醒（同一张卡） ----
        LinearLayout hist = card();
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(14);
        hist.setLayoutParams(hLp);

        LinearLayout balBox = new LinearLayout(this);
        balBox.setOrientation(LinearLayout.VERTICAL);
        balBox.setPadding(dp(18), dp(16), dp(18), dp(14));

        balBox.addView(text("账户会员时长", 12, TEXT3, false));

        LinearLayout balRow = new LinearLayout(this);
        balRow.setOrientation(LinearLayout.HORIZONTAL);
        balRow.setGravity(Gravity.BOTTOM);
        tvBalance = text("—", 30, TEXT, true);
        balRow.addView(tvBalance);
        tvBalanceSub = text("", 11, TEXT3, false);
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bsLp.leftMargin = dp(10);
        bsLp.bottomMargin = dp(5);
        tvBalanceSub.setLayoutParams(bsLp);
        balRow.addView(tvBalanceSub);
        balBox.addView(balRow);
        hist.addView(balBox);

        hist.addView(divider());

        LinearLayout histHead = new LinearLayout(this);
        histHead.setOrientation(LinearLayout.HORIZONTAL);
        histHead.setGravity(Gravity.CENTER_VERTICAL);
        histHead.setPadding(dp(18), dp(16), dp(18), dp(6));
        histHead.addView(text("近一个月领取", 15, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        histSum = text("", 13, ORANGE, true);
        histHead.addView(histSum);
        hist.addView(histHead);

        histBody = new LinearLayout(this);
        histBody.setOrientation(LinearLayout.VERTICAL);
        hist.addView(histBody);

        hist.addView(divider());

        LinearLayout goalRow = new LinearLayout(this);
        goalRow.setOrientation(LinearLayout.HORIZONTAL);
        goalRow.setGravity(Gravity.CENTER_VERTICAL);
        goalRow.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout goalTexts = new LinearLayout(this);
        goalTexts.setOrientation(LinearLayout.VERTICAL);
        goalTexts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        goalTexts.addView(text("攒够就提醒我", 15, TEXT, false));
        TextView goalSub = text("攒到设定天数发通知，点通知直接去兑换", 11, TEXT2, false);
        goalSub.setPadding(0, dp(3), 0, 0);
        goalTexts.addView(goalSub);
        goalRow.addView(goalTexts);
        tvTarget = text("", 14, TEXT3, false);
        goalRow.addView(tvTarget);
        TextView goalArrow = text(" ›", 16, TEXT3, false);
        goalRow.addView(goalArrow);
        goalRow.setClickable(true);
        goalRow.setBackground(ripple());
        goalRow.setOnClickListener(v -> showTargetDialog());
        hist.addView(goalRow);

        root.addView(hist);

        // ---- 环境检查 ----
        LinearLayout env = card();
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eLp.topMargin = dp(14);
        env.setLayoutParams(eLp);

        LinearLayout envHead = new LinearLayout(this);
        envHead.setOrientation(LinearLayout.HORIZONTAL);
        envHead.setGravity(Gravity.CENTER_VERTICAL);
        envHead.setPadding(dp(18), dp(16), dp(18), dp(4));
        envHead.addView(text("环境要求", 15, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        envBadge = text("检查中…", 12, TEXT3, false);
        envHead.addView(envBadge);
        env.addView(envHead);

        envBody = new LinearLayout(this);
        envBody.setOrientation(LinearLayout.VERTICAL);
        env.addView(envBody);

        TextView envTip = text("全部打勾才能自动领，缺哪项点右边按钮补上。", 11, TEXT3, false);
        envTip.setPadding(dp(18), dp(6), dp(18), dp(14));
        tvEnvTip = envTip;
        env.addView(envTip);

        root.addView(env);

        // ---- 说明 ----
        LinearLayout about = card();
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.topMargin = dp(14);
        about.setLayoutParams(aLp);
        about.setPadding(dp(18), dp(16), dp(18), dp(16));

        about.addView(text("它会做什么", 15, TEXT, true));

        String[] lines = new String[]{
                "只做看视频、逛页面、开红包这类安全任务；下载安装、借钱办卡、邀请好友一律跳过。",
                "全程在后台悄悄跑，锁屏也能完成，跑过一天就不再重复。"
        };
        for (int i = 0; i < lines.length; i++) {
            TextView t = text("·  " + lines[i], 12, TEXT2, false);
            t.setLineSpacing(dp(3), 1f);
            t.setPadding(0, i == 0 ? dp(10) : dp(8), 0, 0);
            about.addView(t);
        }
        root.addView(about);

        // 权限提醒（只在缺权限时出现）
        tvWarn = text("", 13, AMBER, true);
        tvWarn.setLineSpacing(dp(3), 1f);
        tvWarn.setPadding(0, dp(16), 0, 0);
        tvWarn.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {}
        });
        root.addView(tvWarn);

        tvFoot = text("", 11, TEXT3, false);
        tvFoot.setGravity(Gravity.CENTER);
        tvFoot.setPadding(0, dp(22), 0, 0);
        root.addView(tvFoot);

        sv.addView(root);
        return sv;
    }
}