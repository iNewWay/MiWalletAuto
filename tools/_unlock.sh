#!/system/bin/sh
# 尝试在锁屏状态下把屏幕点亮并解除锁屏，看能不能真的进到桌面
echo "--- before ---"
dumpsys window | grep -m1 isKeyguardShowing
dumpsys power | grep -m1 mWakefulness
echo "--- locksettings set-disabled true ---"
locksettings set-disabled true 2>&1
echo "--- keyevent 224 ---"
input keyevent 224 2>/dev/null
sleep 2
dumpsys power | grep -m1 mWakefulness
dumpsys window | grep -m1 isKeyguardShowing
echo "--- swipe up ---"
input swipe 540 2000 540 600 2>/dev/null
sleep 2
dumpsys window | grep -m1 isKeyguardShowing
dumpsys activity activities | grep -m1 ResumedActivity
echo "--- restore ---"
locksettings set-disabled false 2>&1
echo done