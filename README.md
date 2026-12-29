# ByeDPI Россия

**ByeDPI Россия** — бесплатный Android-клиент с открытым исходным кодом для диагностики сети, локальной обработки трафика и работы с туннельными протоколами. Приложение объединяет в одном современном интерфейсе **Material 3 Expressive** сразу четыре независимых инструмента: **Cloudflare WARP** (полный стек AmneziaWG 1.0–3.1 и MASQUE с 6 версиями загрузчиков и собственными зеркалами генерации), **ByeDPI** (52 стратегии под российских операторов + конструктор), **VLESS / Xray / Sing-Box** (Reality, Trojan, Shadowsocks, VMess, Hysteria 2 с поддержкой подписок) и встроенный **Telegram MTProto Proxy**, работающий одновременно с WARP. Также есть встроенный чат сообщества, проверка скорости, раздельное туннелирование, полная адаптация под Android TV, темы с Circular Reveal анимацией и OTA-обновления.

[![Release v1.7.5-beta1](https://img.shields.io/badge/Release-v1.7.5--beta1-1d4ed8?style=for-the-badge&logo=github&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/tag/v1.7.5-beta1)
[![Сайт](https://img.shields.io/badge/Сайт-GitHub_Pages-111315?style=for-the-badge&logo=googlechrome&logoColor=white)](https://byedpirussia.github.io/byedpirussia/)
[![Telegram](https://img.shields.io/badge/Telegram-@ByedpiRussia-2CA5E0?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/ByedpiRussia)
[![License: MIT](https://img.shields.io/badge/License-MIT-34a853?style=for-the-badge)](LICENSE)

> **Отказ от ответственности (Disclaimer):** Данное ПО распространяется исключительно в ознакомительных и исследовательских целях. Разработчики не предоставляют собственные прокси-серверы, не собирают трафик и не несут ответственности за действия пользователей. **Пользователь самостоятельно несёт полную ответственность за использование приложения и соблюдение местного законодательства своей страны.**

---

## 📥 Скачать (Android v1.7.5-beta1)

[![Скачать Xray](https://img.shields.io/badge/APK-v1.7.5--beta1_(Xray)-1d4ed8?style=for-the-badge&logo=android&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5-beta1/ByeDPI-Russia-Android-v1.7.5-beta1-Xray.apk)
[![Скачать Sing-Box](https://img.shields.io/badge/APK-v1.7.5--beta1_(SingBox)-34a853?style=for-the-badge&logo=android&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5-beta1/ByeDPI-Russia-Android-v1.7.5-beta1-SingBox.apk)

- **[ByeDPI-Russia-Android-v1.7.5-beta1-Xray.apk](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5-beta1/ByeDPI-Russia-Android-v1.7.5-beta1-Xray.apk)** — сборка на ядре **Xray-core** (рекомендуется большинству пользователей).
- **[ByeDPI-Russia-Android-v1.7.5-beta1-SingBox.apk](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5-beta1/ByeDPI-Russia-Android-v1.7.5-beta1-SingBox.apk)** — сборка на ядре **Sing-box**.
- Обе версии используют одну подпись и `applicationId` (`com.byedpifork.russia`) — можно обновляться поверх без потери настроек.
- В приложении работают **OTA-обновления по воздуху** — новые версии приходят автоматически.

Все новости, обсуждения и баг-репорты — в официальном Telegram-канале: **[t.me/ByedpiRussia](https://t.me/ByedpiRussia)** и на сайте **[byedpirussia.github.io/byedpirussia](https://byedpirussia.github.io/byedpirussia/)**.

---

## ✨ Что нового (v1.7.4 – v1.7.5-beta1)

- **Встроенный чат сообщества (v1.7.5-beta1):** доступен из нижней панели на всех экранах приложения с тремя комнатами — **Общий**, **Помощь** и **Стратегии**.
- **Свои зеркала генератора WARP и параметры генерации:** 4 собственных зеркала, выбор **Русского IP (стандартно)** или **Иностранного IP (бета)**, выбор DNS, IPv6 и профиля обфускации, полноценный стек **AWG 1.0 + 2.0 + 3.0 + 3.1** (`RandomTrailers`, `DisableCookies`, padding), переименование конфигов в списке.
- **TG Proxy одновременно с WARP:** `TgWsProxyService` вынесен в отдельный изолированный процесс (`:tgproxy`) и работает параллельно с WARP, ByeDPI и VLESS.
- **+16 новых стратегий ByeDPI:** всего 52 готовые стратегии под российских операторов (МТС, МегаФон/Yota, Билайн, T2/Tele2, Ростелеком, Дом.ru, МГТС, ТТК, Т-Мобайл, СберМобайл).
- **Темы, языки и Android TV:** исправлено переключение тем (включая чистый AMOLED) с анимацией Circular Reveal, перевод главного экрана на английский и персидский, полная адаптация нового главного экрана под пульт Android TV (D-Pad).

---

## 🔧 Режимы работы

| Режим | Скорость | Назначение |
| :--- | :--- | :--- |
| **WARP (AWG 1.0–3.1 / MASQUE)** | Скорость Cloudflare | Полный туннель через сеть Cloudflare с собственными зеркалами генерации, 15 пресетами обфускации, 6 версиями загрузчиков и выбором DNS / IP |
| **ByeDPI** | Максимальная (без VPN-сервера) | Локальная фрагментация DPI/TLS для YouTube, Discord и браузера (52 стратегии + конструктор и автоподбор) |
| **VLESS (Xray / Sing-Box)** | Зависит от сервера | VLESS Reality, XHTTP, Trojan, Shadowsocks, VMess, Hysteria 2, подписки, массовый пинг-тест и сортировка |
| **TG Proxy** | Высокая | Встроенный локальный MTProto WebSocket прокси (`127.0.0.1:1443`) в изолированном процессе, работает одновременно с WARP |

### Другие возможности
- **Встроенный чат сообщества:** три комнаты (Общий, Помощь, Стратегии) прямо в приложении.
- **Проверка скорости на главной:** замер пинга, скачивания и отдачи через активный туннель.
- **Раздельное туннелирование (Split Tunneling):** автоматическое исключение российских банков, Госуслуг и сервисов, плюс ручные Whitelist / Blacklist.
- **Android TV:** поддержка Leanback и полноценная навигация с пульта (D-Pad).
- **Интерфейс и удобство:** Material You / акцентные темы, AMOLED Dark, HyperOS Focus / Dynamic Island, плитки быстрых настроек, маскировка (камуфляж) и Backup / Restore в JSON.

---

## 🐛 Сообщить о баге

Если нашли проблему — напишите в ветку баг-репортов в Telegram: **[t.me/ByedpiRussia/134](https://t.me/ByedpiRussia/134)** (укажите тип бага, версию и ядро, модель телефона/Android, режим, сеть и приложите скрин или лог).

---

## 🛠️ Сборка из исходников

**Требования:** JDK 17+, Android SDK (API 35, Min SDK 26), Android NDK + CMake `3.22.1`.

```bash
# Сборка Xray-версии
./gradlew :app:assembleXrayRelease

# Сборка Sing-Box-версии
./gradlew :app:assembleSingboxRelease
```

Готовые APK появятся в `app/build/outputs/apk/xray/release/` и `app/build/outputs/apk/singbox/release/`.

---

## 🙏 Используемые open-source проекты

- [ByeDPI](https://github.com/hufrea/byedpi) & [ByeDPIAndroid](https://github.com/dovecoteescapee/ByeDPIAndroid)
- [AmneziaWG Android](https://github.com/amnezia-vpn/amneziawg-android) & [WG Tunnel Android](https://github.com/wgtunnel/android)
- [Xray-core](https://github.com/XTLS/Xray-core) & [sing-box / hiddify-core](https://github.com/hiddify/hiddify-core)
- [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel)
- [tg-ws-proxy-android](https://github.com/amurcanov/tg-ws-proxy-android)

---

## 📄 Лицензия

Проект распространяется по лицензии **MIT** — подробности в [LICENSE](LICENSE).
