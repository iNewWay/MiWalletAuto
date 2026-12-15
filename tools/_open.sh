#!/system/bin/sh
am start -n com.mipay.wallet/com.xiaomi.jr.scaffold.LinkableActivity \
  -d 'https://m.jr.airstarfinance.net/mp/activity/videoActivity?from=mipay_indexcard_TVcard&_noDarkMode=true&_transparentNaviBar=true&_statusBarHeight=127&mwaSilent=1' >/dev/null 2>&1
sleep 6
dumpsys activity activities | grep -m2 -E 'topResumedActivity|mResumedActivity'