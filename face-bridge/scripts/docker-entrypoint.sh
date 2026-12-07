#!/bin/sh
# ISUP mode (Hikvision): the vendor SDK is mounted read-only at ISUP_SDK_DIR. Some SDK packages carry OpenSSL 1.0.2
# as libcrypto.so/libssl.so next to the 1.1.1 .so.1.1 files; mixing them breaks ISUP 5.0 encryption. Use a runtime
# copy where both names point at 1.1, and let the SDK resolve its own libraries from there.
set -e
if [ "$DEVICE_PROTOCOL" = "isup" ]; then
  src="${ISUP_SDK_DIR:-/opt/isup-sdk}"
  dst=/tmp/isup-sdk
  rm -rf "$dst" && cp -a "$src" "$dst"
  for lib in libcrypto libssl; do
    [ -f "$dst/$lib.so.1.1" ] && ln -sf "$lib.so.1.1" "$dst/$lib.so"
  done
  export ISUP_SDK_DIR="$dst" LD_LIBRARY_PATH="$dst${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
fi
exec "$@"
