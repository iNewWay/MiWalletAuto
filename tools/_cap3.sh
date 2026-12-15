#!/system/bin/sh
f=$(ls -t /sdcard/Download/MiWalletAuto/capture_*.jsonl 2>/dev/null | head -1)
echo "file=$f"
grep -o '"u":"[^"]*"' "$f" | sed 's/"u":"//; s/"$//' | sed 's/?.*//' | sort | uniq -c | sort -rn