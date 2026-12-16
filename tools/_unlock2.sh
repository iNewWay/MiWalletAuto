#!/system/bin/sh
# 关掉锁屏 -> 灭屏 -> 亮屏，让锁屏重新走一遍，看是不是真的不锁了
echo "--- disable lockscreen ---"
locksettings set-disabled true 2>&1
echo "--- screen off ---"
input keyevent 26 2>/dev/null
sleep 3
dumpsys power | grep -m1 mWakefulness
echo "--- screen on ---"
input keyevent 224 2>/dev/null
sleep 3
dumpsys power | grep -m1 mWakefulness
dumpsys window | grep -m1 isKeyguardShowing
dumpsys activity activities | grep -m1 ResumedActivity
echo "--- try open activity ---"
am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity -d 'https://m.jr.airstarfinance.net/mp/activity/videoActivity?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true&_statusBarHeight=127&mwaSilent=1' >/dev/null 2>&1
sleep 6
dumpsys window | grep -m1 isKeyguardShowing
dumpsys activity activities | grep -m1 ResumedActivity
echo "--- restore ---"
locksettings set-disabled false 2>&1
done_marker=1
echo done