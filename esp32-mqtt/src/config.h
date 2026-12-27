#pragma once

#include <Arduino.h>

// ESP32-S3 hỗ trợ Wi-Fi 2.4 GHz. Tạo src/config.local.h để giữ credential ngoài source control.
#if __has_include("config.local.h")
#include "config.local.h"
#else
static constexpr char WIFI_SSID[] = "YOUR_WIFI_2G";
static constexpr char WIFI_PASS[] = "YOUR_WIFI_PASSWORD";
#endif

// Broker mặc định dùng chung với Spring Boot. Với Mosquitto local, đặt host thành IPv4 LAN
// của máy tính (không dùng localhost vì ESP32 là thiết bị riêng trên mạng).
static constexpr char MQTT_HOST[] = "broker.emqx.io";
static constexpr uint16_t MQTT_PORT = 1883;
static constexpr char MQTT_PREFIX[] = "smarthome/gnaoh05";
static constexpr char MQTT_USER[] = "";
static constexpr char MQTT_PASS[] = "";

struct DevicePin {
  const char *room;
  const char *device;
  uint8_t pin;
  bool activeLow;
};

// Mapping cho board ESP32-S3 DevKitC-1 theo yêu cầu phần cứng: chỉ GPIO 4-14.
// Không dùng GPIO USB/UART/strapping/flash/PSRAM ngoài dải này; kiểm tra revision board trước khi đấu dây.
// GPIO 8 điều khiển relay bình nóng lạnh: chỉ dùng module relay cách ly phù hợp tải AC 220V.
// activeLow mặc định false; đổi true nếu module relay kích mức thấp.
static const DevicePin DEVICES[] = {
  {"phong_khach",    "light",  4,  false},
  {"phong_khach",    "ac",     5,  false},
  {"phong_ve_sinh",  "light",  6,  false},
  {"phong_ve_sinh",  "vent",   7,  false},
  {"phong_ve_sinh",  "heater", 8,  false},
  {"phong_bep",      "light",  9,  false},
  {"phong_bep",      "hood",   10, false},
  {"phong_ngu",      "light",  11, false},
  {"phong_ngu",      "ac",     12, false},
  {"phong_lam_viec", "light",  13, false},
  {"cua_nha",        "door",   14, false},
};

static constexpr size_t DEVICE_COUNT = sizeof(DEVICES) / sizeof(DEVICES[0]);
