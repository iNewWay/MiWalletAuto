#!/system/bin/sh
f=$(ls -t /sdcard/Download/MiWalletAuto/capture_*.jsonl 2>/dev/null | head -1)
echo "file=$f size=$(wc -c < $f) lines=$(wc -l < $f)"
echo "--- head line truncated ---"
head -c 600 "$f"
echo ""
echo "--- keys ---"
head -1 "$f" | tr ',' '\n' | head -12