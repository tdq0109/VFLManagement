# Broker MQTT cho chế độ SERVER — xem entrypoint.sh. Không chứa mật khẩu: tài khoản dựng từ biến môi trường.
FROM eclipse-mosquitto:2.0.20

COPY entrypoint.sh /usr/local/bin/face-mqtt-entrypoint.sh
RUN chmod 0755 /usr/local/bin/face-mqtt-entrypoint.sh

EXPOSE 1883
ENTRYPOINT ["/usr/local/bin/face-mqtt-entrypoint.sh"]
