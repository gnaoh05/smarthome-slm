#include <Arduino.h>
#include <WiFi.h>
#include <PubSubClient.h>
#include <cstdio>
#include <cstring>
#include "config.h"

WiFiClient networkClient;
PubSubClient mqtt(networkClient);
char clientId[40];
char statusTopic[128];
unsigned long lastWifiAttempt = 0;
unsigned long lastMqttAttempt = 0;
bool wasMqttConnected = false;

bool isOnState(const char *device, const char *state, bool *known) {
  *known = true;
  if (strcmp(device, "door") == 0) {
    if (strcmp(state, "locked") == 0) return false;
    if (strcmp(state, "unlocked") == 0 || strcmp(state, "open") == 0) return true;
    *known = false;
    return false;
  }
  if (strcmp(state, "off") == 0) return false;
  if (strcmp(state, "on") == 0 || strcmp(state, "white") == 0 || strcmp(state, "warm") == 0 ||
      strcmp(state, "movie") == 0 || strcmp(state, "relax") == 0 || strcmp(state, "night") == 0) return true;
  *known = false;
  return false;
}

void onMqttMessage(char *topic, uint8_t *payload, unsigned int length) {
  char state[24];
  if (length == 0 || length >= sizeof(state)) {
    Serial.println("[WARN] Payload rỗng hoặc quá dài, bỏ qua.");
    return;
  }
  memcpy(state, payload, length);
  state[length] = '\0';

  for (size_t i = 0; i < DEVICE_COUNT; ++i) {
    char expected[160];
    snprintf(expected, sizeof(expected), "%s/%s/%s/set", MQTT_PREFIX, DEVICES[i].room, DEVICES[i].device);
    if (strcmp(topic, expected) != 0) continue;

    bool known = false;
    const bool logicalOn = isOnState(DEVICES[i].device, state, &known);
    if (!known) {
      Serial.printf("[WARN] State không hỗ trợ: %s/%s <= %s\n", DEVICES[i].room, DEVICES[i].device, state);
      return;
    }
    const bool pinHigh = DEVICES[i].activeLow ? !logicalOn : logicalOn;
    digitalWrite(DEVICES[i].pin, pinHigh ? HIGH : LOW);

    char stateTopic[160];
    snprintf(stateTopic, sizeof(stateTopic), "%s/%s/%s/state", MQTT_PREFIX, DEVICES[i].room, DEVICES[i].device);
    mqtt.publish(stateTopic, state, true);
    Serial.printf("[OK] %s/%s -> %s (GPIO %u = %s)\n", DEVICES[i].room, DEVICES[i].device, state,
                  DEVICES[i].pin, logicalOn ? "ON" : "OFF");
    return;
  }
  Serial.printf("[INFO] Không có GPIO mapping cho topic: %s\n", topic);
}

void setPinsSafeOff() {
  for (size_t i = 0; i < DEVICE_COUNT; ++i) {
    const uint8_t offLevel = DEVICES[i].activeLow ? HIGH : LOW;
    digitalWrite(DEVICES[i].pin, offLevel);
    pinMode(DEVICES[i].pin, OUTPUT);
  }
}

void beginWifiIfDue() {
  if (WiFi.status() == WL_CONNECTED || millis() - lastWifiAttempt < 10000UL) return;
  lastWifiAttempt = millis();
  Serial.printf("[WiFi] Đang kết nối SSID '%s' (2.4 GHz)...\n", WIFI_SSID);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
}

void beginMqttIfDue() {
  if (WiFi.status() != WL_CONNECTED || mqtt.connected() || millis() - lastMqttAttempt < 5000UL) return;
  lastMqttAttempt = millis();
  // PubSubClient connect có timeout hữu hạn; vòng loop vẫn tiếp tục thử theo lịch millis().
  mqtt.setSocketTimeout(2);
  Serial.printf("[MQTT] Đang kết nối %s:%u...\n", MQTT_HOST, MQTT_PORT);
  bool ok;
  if (MQTT_USER[0] != '\0') {
    ok = mqtt.connect(clientId, MQTT_USER, MQTT_PASS, statusTopic, 1, true, "offline");
  } else {
    ok = mqtt.connect(clientId, nullptr, nullptr, statusTopic, 1, true, "offline");
  }
  if (!ok) {
    Serial.printf("[MQTT] Kết nối chưa thành công, state=%d; sẽ thử lại.\n", mqtt.state());
    return;
  }
  mqtt.publish(statusTopic, "online", true);
  char setTopic[128];
  snprintf(setTopic, sizeof(setTopic), "%s/+/+/set", MQTT_PREFIX);
  mqtt.subscribe(setTopic, 1);
  Serial.printf("[MQTT] Online; đã subscribe %s\n", setTopic);
}

void setup() {
  Serial.begin(115200);
  delay(100);
  setPinsSafeOff();
  snprintf(clientId, sizeof(clientId), "smarthome-esp32-%08lX",
           static_cast<unsigned long>(ESP.getEfuseMac() & 0xFFFFFFFFUL));
  snprintf(statusTopic, sizeof(statusTopic), "%s/esp32/status", MQTT_PREFIX);

  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);
  mqtt.setServer(MQTT_HOST, MQTT_PORT);
  mqtt.setCallback(onMqttMessage);
  mqtt.setBufferSize(256);
  beginWifiIfDue();
  Serial.println("SmartHome MQTT ESP32-S3 DevKitC-1 sẵn sàng (UART CH343, GPIO 4-14).");
}

void loop() {
  beginWifiIfDue();
  beginMqttIfDue();
  if (mqtt.connected()) {
    if (!wasMqttConnected) {
      wasMqttConnected = true;
      mqtt.publish(statusTopic, "online", true);
    }
    mqtt.loop();
  } else if (wasMqttConnected) {
    wasMqttConnected = false;
    Serial.println("[MQTT] Offline; đang chờ reconnect.");
  }
  delay(5);
}
