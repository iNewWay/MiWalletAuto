#!/system/bin/sh
echo "--- locksettings ---"
locksettings get-disabled 2>&1
echo "--- settings secure lockscreen.disabled ---"
settings get secure lockscreen.disabled 2>&1
echo "--- trust ---"
dumpsys trust 2>/dev/null | grep -m6 -iE "secure|StrongAuth|deviceLocked"
echo "--- am start ---"
am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity -d 'https://m.jr.airstarfinance.net/mp/activity/videoActivity?from=mipay_indexcard_TVcard&mwaSilent=1' 2>&1 | head -6
sleep 5
echo "--- after ---"
dumpsys activity activities | grep -m1 ResumedActivity
dumpsys window | grep -m1 isKeyguardShowing