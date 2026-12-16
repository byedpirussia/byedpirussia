# ByeDPI Россия

**ByeDPI Россия** — бесплатный Android-клиент с открытым исходным кодом для диагностики сети, локальной обработки трафика и работы с туннельными протоколами. Приложение объединяет в одном современном интерфейсе **Material 3 Expressive** сразу четыре независимых инструмента: **Cloudflare WARP** (AmneziaWG 3.1 / MASQUE с 6 версиями загрузчиков), **ByeDPI** (32 стратегии + конструктор), **VLESS / Xray / Sing-Box** (Reality, Trojan, Shadowsocks, VMess, Hysteria 2 с поддержкой подписок) и встроенный **Telegram MTProto Proxy**. Также есть встроенная проверка скорости, раздельное туннелирование с авто-исключением российских сервисов и банков, режим для Android TV, кастомизация и OTA-обновления.

[![Release v1.7.3](https://img.shields.io/badge/Release-v1.7.3-5c6eff?style=for-the-badge&logo=github&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/tag/v1.7.3)
[![Telegram](https://img.shields.io/badge/Telegram-@ByedpiRussia-2CA5E0?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/ByedpiRussia)
[![License: MIT](https://img.shields.io/badge/License-MIT-34a853?style=for-the-badge)](LICENSE)

> **Отказ от ответственности (Disclaimer):** Данное ПО распространяется исключительно в ознакомительных и исследовательских целях. Разработчики не предоставляют собственные прокси-серверы, не собирают трафик и не несут ответственности за действия пользователей. **Пользователь самостоятельно несёт полную ответственность за использование приложения и соблюдение местного законодательства своей страны.**

---

## 📥 Скачать (Android v1.7.3)

[![Скачать Xray](https://img.shields.io/badge/APK-v1.7.3_(Xray)-5c6eff?style=for-the-badge&logo=android&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.3/ByeDPI-Russia-Android-v1.7.3-Xray.apk)
[![Скачать Sing-Box](https://img.shields.io/badge/APK-v1.7.3_(SingBox)-34a853?style=for-the-badge&logo=android&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.3/ByeDPI-Russia-Android-v1.7.3-SingBox.apk)

- **[ByeDPI-Russia-Android-v1.7.3-Xray.apk](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.3/ByeDPI-Russia-Android-v1.7.3-Xray.apk)** — сборка на ядре **Xray-core** (рекомендуется большинству пользователей).
- **[ByeDPI-Russia-Android-v1.7.3-SingBox.apk](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.3/ByeDPI-Russia-Android-v1.7.3-SingBox.apk)** — сборка на ядре **Sing-box**.
- Обе версии используют одну подпись и `applicationId` (`com.byedpifork.russia`) — можно обновляться поверх без потери настроек.
- В приложении работают **OTA-обновления по воздуху** — новые версии приходят автоматически.

Все новости, обсуждения и баг-репорты — в официальном Telegram-канале: **[t.me/ByedpiRussia](https://t.me/ByedpiRussia)**.

---

## ✨ Что нового в v1.7.3

- **Загрузчики WARP (6 версий):** выбор между `1.7.3`, `1.7`, `1.6.9.9`, `1.6.5`, `1.6.4` и `1.6` прямо с главного экрана. У каждого загрузчика отдельные настройки и свой список конфигов; неподдерживаемые старой версией опции помечаются автоматически.
- **Новый главный экран (Material 3 Expressive):** чистый интерфейс с пружинными анимациями, переключателем `AWG 3.1 / MASQUE` на главной и отключением нажатием на главную кнопку.
- **Встроенная проверка скорости:** замер пинга, скачивания и отдачи прямо на главной странице с маршрутизацией через активный туннель (WARP / VLESS / ByeDPI) и проверкой страны выхода.
- **Стабильность (20+ исправленных багов):** `VlessVpnService` вынесен в отдельный процесс (`:vless`), что устранило вылеты при переключении WARP/VLESS; убраны фризы списка серверов VLESS; исправлены ошибки в WARP, MASQUE, OTA и настройках.

---

## 🔧 Режимы работы

| Режим | Скорость | Назначение |
| :--- | :--- | :--- |
| **WARP (AWG 3.1 / MASQUE)** | Скорость Cloudflare | Полный туннель через сеть Cloudflare с 15 пресетами обфускации (`Jc/Jmin/Jmax`), 6 версиями загрузчиков и выбором DNS |
| **ByeDPI** | Максимальная (без VPN-сервера) | Локальная фрагментация DPI/TLS для YouTube, Discord и браузера (32 стратегии + конструктор и автоподбор) |
| **VLESS (Xray / Sing-Box)** | Зависит от сервера | VLESS Reality, Trojan, Shadowsocks, VMess, Hysteria 2, подписки, массовый пинг-тест и сортировка |
| **TG Proxy** | Высокая | Встроенный локальный MTProto WebSocket прокси (`127.0.0.1:1443`) с постоянным секретом |

### Другие возможности
- **Раздельное туннелирование (Split Tunneling):** автоматическое исключение российских банков, Госуслуг и сервисов, плюс ручные Whitelist / Blacklist.
- **Игровой режим:** оптимизация MTU и keepalive для стабильных UDP-сессий и мобильных сетей.
- **Android TV:** поддержка Leanback и навигация с пульта (D-Pad).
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
