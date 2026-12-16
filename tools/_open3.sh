#!/system/bin/sh
echo "--- before ---"
dumpsys power | grep -m1 mWakefulness
dumpsys window | grep -m1 isKeyguardShowing
dumpsys activity activities | grep -m1 ResumedActivity
echo "--- am start (fresh) ---"
am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity -d 'https://m.jr.airstarfinance.net/mp/activity/videoActivity?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true&_statusBarHeight=127&mwaSilent=1' 2>&1 | head -4
sleep 6
echo "--- after ---"
dumpsys power | grep -m1 mWakefulness
dumpsys window | grep -m1 isKeyguardShowing
dumpsys activity activities | grep -m1 ResumedActivity