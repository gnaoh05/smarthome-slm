"""A tiny retained-state MQTT simulator for the SmartHome device fleet."""

from __future__ import annotations

import json
import os
import socket
import time
import argparse

import paho.mqtt.client as mqtt


BROKER_HOST = os.getenv("MQTT_HOST", os.getenv("MQTT_BROKER_HOST", "broker.emqx.io"))
BROKER_PORT = int(os.getenv("MQTT_PORT", "1883"))
TOPIC_PREFIX = os.getenv("MQTT_PREFIX", "smarthome/gnaoh05").strip("/")
MQTT_USER = os.getenv("MQTT_USER", "")
MQTT_PASS = os.getenv("MQTT_PASS", "")
CLIENT_ID = os.getenv("MQTT_CLIENT_ID", f"smarthome-simulator-{socket.gethostname()}-{os.getpid()}")
ROOM_DEVICE_STATES = {
    "phong_khach": {"light": {"white", "warm", "movie", "off"}, "ac": {"on", "off"}, "fan": {"on", "off"}, "media": {"on", "off"}, "curtain": {"on", "off"}},
    "phong_bep": {"stove": {"on", "off"}, "light": {"on", "off"}, "tableLight": {"on", "off"}, "hood": {"on", "off"}, "fan": {"on", "off"}},
    "phong_ngu": {"light": {"white", "relax", "night", "off"}, "ac": {"on", "off"}, "fan": {"on", "off"}, "media": {"on", "off"}, "computer": {"on", "off"}, "curtain": {"on", "off"}},
    "phong_lam_viec": {"light": {"on", "off"}, "deskLight": {"on", "off"}, "computer": {"on", "off"}, "ac": {"on", "off"}, "fan": {"on", "off"}, "curtain": {"on", "off"}},
    "cua_nha": {"door": {"locked", "unlocked", "open"}, "light": {"on", "off"}},
    "phong_ve_sinh": {"light": {"on", "off"}, "vent": {"on", "off"}, "heater": {"on", "off"}},
}
DEFAULT_DEVICE_STATES = {
    room_slug: {
        device: "locked" if device == "door" else "off"
        for device in devices
    }
    for room_slug, devices in ROOM_DEVICE_STATES.items()
}


def on_connect(client, _userdata, _flags, reason_code, *_extra):
    code = getattr(reason_code, "value", reason_code)
    if int(code) != 0:
        print(f"[MQTT] Kết nối thất bại: {reason_code}", flush=True)
        return
    print(f"[MQTT] Đã kết nối {BROKER_HOST}:{BROKER_PORT}, prefix={TOPIC_PREFIX}", flush=True)
    client.subscribe(
        [
            (f"{TOPIC_PREFIX}/+/+/set", 1),
            (f"{TOPIC_PREFIX}/events/last", 1),
            (f"{TOPIC_PREFIX}/esp32/status", 1),
        ]
    )


def on_message(client, _userdata, message):
    topic = message.topic
    payload = message.payload.decode("utf-8", errors="replace").strip()
    base = f"{TOPIC_PREFIX}/"
    if topic == f"{TOPIC_PREFIX}/esp32/status":
        print(f"[ESP32] {payload or 'trạng thái rỗng'}", flush=True)
        return
    if topic == f"{TOPIC_PREFIX}/events/last":
        try:
            print(f"[EVENT] {json.dumps(json.loads(payload), ensure_ascii=False)}", flush=True)
        except json.JSONDecodeError:
            print(f"[EVENT] {payload}", flush=True)
        return
    if not topic.startswith(base) or not topic.endswith("/set"):
        return

    parts = topic[len(base) :].split("/")
    if len(parts) != 3 or not parts[0] or not parts[1] or parts[2] != "set":
        print(f"[MQTT] Bỏ qua topic không hợp lệ: {topic}", flush=True)
        return
    room_slug, device, _ = parts
    allowed_states = ROOM_DEVICE_STATES.get(room_slug, {}).get(device)
    if allowed_states is None or payload not in allowed_states:
        print(f"[REJECT] Topic/state ngoài ROOM_DEVICES: {room_slug}/{device} <= {payload}", flush=True)
        return
    print(f"[CMD] {room_slug}/{device} <= {payload}", flush=True)
    state_topic = f"{TOPIC_PREFIX}/{room_slug}/{device}/state"
    client.publish(state_topic, payload.encode("utf-8"), qos=1, retain=True)
    print(f"[ACK] {state_topic} <= {payload} (retained)", flush=True)


def reset_all_retained_states(client, timeout_seconds: float = 10.0) -> int:
    """Overwrite every device's retained /state value with its safe default."""
    published = 0
    for room_slug, devices in DEFAULT_DEVICE_STATES.items():
        for device, state in devices.items():
            if state not in ROOM_DEVICE_STATES[room_slug][device]:
                raise ValueError(f"Default state ngoài ma trận: {room_slug}/{device} <= {state}")
            topic = f"{TOPIC_PREFIX}/{room_slug}/{device}/state"
            info = client.publish(topic, state.encode("utf-8"), qos=1, retain=True)
            if info.rc != mqtt.MQTT_ERR_SUCCESS:
                raise mqtt.MQTTException(f"Không publish được retained state {topic}: rc={info.rc}")
            info.wait_for_publish(timeout=timeout_seconds)
            if not info.is_published():
                raise TimeoutError(f"Hết thời gian chờ PUBACK cho {topic}")
            print(f"[RESET] {topic} <= {state} (retained)", flush=True)
            published += 1
    return published


def main():
    parser = argparse.ArgumentParser(description="Simulator MQTT thiết bị SmartHome")
    parser.add_argument(
        "--reset-all",
        action="store_true",
        help="Publish off/locked retain=True lên topic state của toàn bộ thiết bị rồi thoát",
    )
    args = parser.parse_args()

    try:
        client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=CLIENT_ID)
    except (AttributeError, TypeError):
        client = mqtt.Client(client_id=CLIENT_ID)
    if MQTT_USER:
        client.username_pw_set(MQTT_USER, MQTT_PASS)
    client.on_connect = on_connect
    client.on_message = on_message
    client.reconnect_delay_set(min_delay=1, max_delay=30)

    if args.reset_all:
        client.connect(BROKER_HOST, BROKER_PORT, keepalive=30)
        client.loop_start()
        try:
            deadline = time.monotonic() + 10.0
            while not client.is_connected() and time.monotonic() < deadline:
                time.sleep(0.05)
            if not client.is_connected():
                raise TimeoutError(f"Không kết nối được MQTT broker {BROKER_HOST}:{BROKER_PORT}")
            count = reset_all_retained_states(client)
            print(f"[RESET] Hoàn tất: {count} retained device states đã về off/locked.", flush=True)
        finally:
            client.disconnect()
            client.loop_stop()
        return

    while True:
        try:
            client.connect(BROKER_HOST, BROKER_PORT, keepalive=30)
            client.loop_forever(retry_first_connection=True)
        except KeyboardInterrupt:
            print("[MQTT] Đã dừng simulator.", flush=True)
            break
        except (OSError, mqtt.MQTTException) as error:
            print(f"[MQTT] Mất kết nối: {error}; thử lại sau 5 giây", flush=True)
            time.sleep(5)
    client.disconnect()


if __name__ == "__main__":
    main()
