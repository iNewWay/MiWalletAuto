#!/system/bin/sh
# 熄屏，模拟半夜状态
input keyevent 223 2>/dev/null
sleep 4
dumpsys power | grep -m1 mWakefulness
dumpsys window | grep -m1 isKeyguardShowing
dumpsys activity activities | grep -m1 ResumedActivity