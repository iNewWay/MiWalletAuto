#!/system/bin/sh
f=$(ls -t /sdcard/Download/MiWalletAuto/capture_*.jsonl 2>/dev/null | head -1)
echo "file=$f"
grep -o '"url":"[^"]*"' "$f" | tail -40