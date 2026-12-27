# SmartHome MQTT topics và ma trận thiết bị

Spring Boot là đầu mối MQTT; Expo chỉ gọi REST. Prefix mặc định `smarthome/gnaoh05`. Ma trận dưới đây khớp `ROOM_DEVICES` của app và allowlist Java/Python.

| Phòng / slug | Thiết bị app (`device`) | State hợp lệ |
|---|---|---|
| Phòng khách / `phong_khach` | Đèn (`light`), Điều Hòa (`ac`), Quạt (`fan`), Tivi / Loa (`media`), Rèm (`curtain`) | light: `white/warm/movie/off`; còn lại: `on/off` |
| Phòng bếp / `phong_bep` | Bếp/Ấm (`stove`), Đèn (`light`), Đèn Bàn Ăn (`tableLight`), Quạt Hút Mùi (`hood`), Quạt (`fan`) | `on/off` |
| Phòng ngủ / `phong_ngu` | Đèn (`light`), Điều Hòa (`ac`), Quạt (`fan`), Tivi/Loa (`media`), Máy Tính (`computer`), Rèm (`curtain`) | light: `white/relax/night/off`; còn lại: `on/off` |
| Phòng làm việc / `phong_lam_viec` | Đèn (`light`), Đèn Bàn (`deskLight`), Máy Tính (`computer`), Điều Hòa (`ac`), Quạt (`fan`), Rèm (`curtain`) | `on/off` |
| Cửa nhà / `cua_nha` | Cửa (`door`), Đèn Sảnh (`light`) | door: `locked/unlocked/open`; light: `on/off` |
| Phòng vệ sinh / `phong_ve_sinh` | Đèn (`light`), Quạt Thông Gió (`vent`), Bình Nóng Lạnh (`heater`) | `on/off` |

Topics:

| Mục đích | Mẫu | Retained |
|---|---|---|
| Lệnh | `smarthome/gnaoh05/{room_slug}/{device}/set` | Không |
| Trạng thái xác nhận | `smarthome/gnaoh05/{room_slug}/{device}/state` | Có |
| Batch gần nhất | `smarthome/gnaoh05/events/last` | Có |
| ESP32 status | `smarthome/gnaoh05/esp32/status` | Có (`online`/`offline`) |

REST: `GET /api/mqtt/status`, `POST /api/mqtt/publish`, `POST /api/mqtt/commands`. Khi broker offline, app giữ state local và ghi `[MQTT lỗi]`.

## ESP32-S3 DevKitC-1 GPIO

`platformio.ini` chọn `board = esp32-s3-devkitc-1`, upload mặc định `COM9` (CH343/UART). Không thêm `ARDUINO_USB_CDC_ON_BOOT`. GPIO logic 3.3V; dùng relay/driver cách ly, không nối tải AC 220V trực tiếp. Chỉ dùng dải GPIO 4–14 theo cấu hình này.

| Room/device | GPIO | Ghi chú |
|---|---:|---|
| `phong_khach/light` | 4 | |
| `phong_khach/ac` | 5 | |
| `phong_ve_sinh/light` | 6 | |
| `phong_ve_sinh/vent` | 7 | |
| `phong_ve_sinh/heater` | 8 | Relay cách ly phù hợp tải; kiểm tra an toàn nhiệt |
| `phong_bep/light` | 9 | |
| `phong_bep/hood` | 10 | |
| `phong_ngu/light` | 11 | |
| `phong_ngu/ac` | 12 | |
| `phong_lam_viec/light` | 13 | |
| `cua_nha/door` | 14 | `locked` = OFF; `unlocked/open` = ON |

Thiết bị app **chưa có GPIO thật** vì dải 4–14 đã dùng hết: Phòng khách `fan/media/curtain`; Phòng bếp `stove/tableLight/fan`; Phòng ngủ `fan/media/computer/curtain`; Phòng làm việc `deskLight/computer/ac/fan/curtain`; Cửa nhà `light`. Những thiết bị này vẫn chạy qua simulator MQTT. Không gán thêm GPIO ngoài dải yêu cầu nếu chưa xác nhận sơ đồ board và chân ngoại vi.

## Broker và chạy

Mặc định `broker.emqx.io:1883`. Mosquitto local: Spring Boot dùng `tcp://localhost:1883`, simulator dùng `MQTT_HOST=localhost`; ESP32 phải dùng IPv4 LAN của máy tính. Wi‑Fi đặt riêng trong `esp32-mqtt/src/config.local.h` (file local bị ignore); không bật USB CDC vì board nối UART CH343.

1. Ollama: `ollama serve`; bảo đảm model `qwen3-smarthome` đã cài.
2. Spring Boot: trong `backend-springboot`, `mvn spring-boot:run`.
3. Simulator: từ thư mục gốc, `& .\.venv\Scripts\python.exe server\mqtt_sim_device.py`.
4. Expo: trong `mobile-expo`, `npm start`; nhập IP LAN máy tính nếu cần.
5. ESP32-S3: trong `esp32-mqtt`, `pio run -t upload`, rồi `pio device monitor`.

PowerShell quick test:

```powershell
curl.exe -X POST http://localhost:8000/api/mqtt/publish -H "Content-Type: application/json" -d '{"room":"phòng khách","device":"media","state":"on","source":"manual"}'
```
