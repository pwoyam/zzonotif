#!/usr/bin/env bash
# ساخت keystore انتشار zzoNotif — فقط یک بار، روی کامپیوتر خودتان.
# فایل ساخته‌شده و رمزها را هرگز در گیت نگذارید؛ از آن بکاپ امن بگیرید.
# اگر keystore گم شود، کاربران نمی‌توانند روی نسخهٔ قبلی آپدیت کنند.
set -euo pipefail
OUT="${1:-zzonotif-release.jks}"
if [ -f "$OUT" ]; then echo "فایل $OUT از قبل هست؛ بازنویسی نمی‌کنم."; exit 1; fi
read -rsp "رمز keystore (KEYSTORE_PASSWORD): " STORE_PASS; echo
read -rsp "رمز کلید (KEY_PASSWORD): " KEY_PASS; echo
keytool -genkeypair -v -keystore "$OUT" -storepass "$STORE_PASS" \
  -alias zzonotif -keypass "$KEY_PASS" \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=zzoNotif"
echo
echo "ساخته شد: $OUT"
echo "حالا در GitHub > Settings > Secrets and variables > Actions این چهار سکرت را بگذارید:"
echo "  KEYSTORE_BASE64   = خروجی دستور: base64 -w0 $OUT   (در مک: base64 -i $OUT)"
echo "  KEYSTORE_PASSWORD = رمز keystore"
echo "  KEY_ALIAS         = zzonotif"
echo "  KEY_PASSWORD      = رمز کلید"
