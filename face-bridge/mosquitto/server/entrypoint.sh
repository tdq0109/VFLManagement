#!/bin/sh
# Broker MQTT cho chế độ SERVER (máy chấm công kết nối qua mạng ngoài vào máy chạy CRM).
#
# Mỗi lần khởi động dựng lại cấu hình từ biến môi trường — không có file mật khẩu nào nằm trong repo hay ảnh:
#   MQTT_BRIDGE_USER / MQTT_BRIDGE_PASS   tài khoản của face-bridge: đọc / ghi mọi topic mqtt/face/#
#   MQTT_DEVICE_USER / MQTT_DEVICE_PASS   tài khoản nhập trên máy chấm công (trang MQTT của máy)
#
# ACL cho máy chấm công (client id của máy = số serial, vd 2568049 — đã thấy trong log broker):
#   đọc  mqtt/face/<sn>            lệnh gửi cho CHÍNH máy đó (EditPerson, DelPerson, PushAck...)
#   ghi  mqtt/face/<sn>/<một cấp>   Rec / Snap / Ack của máy đó
#   ghi  mqtt/face/basic, mqtt/face/heartbeat
# Máy KHÔNG ghi được vào topic lệnh (mqtt/face/<sn>) — lộ mật khẩu máy cũng không giả được lệnh thêm khuôn mặt.
# Dùng "/+" chứ không "/#": "mqtt/face/<sn>/#" khớp cả chính "mqtt/face/<sn>".
set -eu

: "${MQTT_BRIDGE_PASS:?Thiếu MQTT_BRIDGE_PASS (FACE_MQTT_BRIDGE_PASS trong .env)}"
: "${MQTT_DEVICE_PASS:?Thiếu MQTT_DEVICE_PASS (FACE_MQTT_DEVICE_PASS trong .env)}"
MQTT_BRIDGE_USER="${MQTT_BRIDGE_USER:-face-bridge}"
MQTT_DEVICE_USER="${MQTT_DEVICE_USER:-faceagent}"
[ "$MQTT_BRIDGE_USER" != "$MQTT_DEVICE_USER" ] || { echo "MQTT_BRIDGE_USER phải khác MQTT_DEVICE_USER" >&2; exit 1; }

C=/mosquitto/run
umask 077
mkdir -p "$C" /mosquitto/data
rm -f "$C/passwd" "$C/acl"

cat > "$C/mosquitto.conf" <<EOF
persistence true
persistence_location /mosquitto/data/
log_dest stdout
log_type error
log_type warning
log_type notice
log_type information
connection_messages true
log_timestamp_format %Y-%m-%dT%H:%M:%S
listener 1883 0.0.0.0
allow_anonymous false
password_file $C/passwd
acl_file $C/acl
# Ảnh base64 trong EditPerson / Snap ~100 KB; chặn gói bất thường.
max_packet_size ${MQTT_MAX_PACKET:-2097152}
max_queued_messages 10000
max_connections ${MQTT_MAX_CONNECTIONS:-200}
EOF

touch "$C/passwd"
mosquitto_passwd -b "$C/passwd" "$MQTT_BRIDGE_USER" "$MQTT_BRIDGE_PASS"
mosquitto_passwd -b "$C/passwd" "$MQTT_DEVICE_USER" "$MQTT_DEVICE_PASS"

cat > "$C/acl" <<EOF
user $MQTT_BRIDGE_USER
topic readwrite mqtt/face/#

user $MQTT_DEVICE_USER
topic write mqtt/face/basic
topic write mqtt/face/heartbeat

pattern read mqtt/face/%c
pattern write mqtt/face/%c/+
EOF

chown -R mosquitto:mosquitto "$C" /mosquitto/data
chmod 0700 "$C"
chmod 0600 "$C/passwd" "$C/acl"
echo "Broker: tài khoản bridge '$MQTT_BRIDGE_USER', máy chấm công '$MQTT_DEVICE_USER' (ACL theo số serial)."
exec mosquitto -c "$C/mosquitto.conf"
