# ByeDPI Россия

**ByeDPI Россия** — бесплатный Android-клиент с открытым исходным кодом для диагностики сети, локальной обработки трафика и работы с туннельными протоколами. Приложение объединяет в одном современном интерфейсе **Material 3 Expressive** сразу четыре независимых инструмента: **Cloudflare WARP** (полный стек AmneziaWG 1.0–3.1 и MASQUE с 6 версиями загрузчиков и собственными зеркалами генерации), **ByeDPI** (52 стратегии под российских операторов + конструктор), **VLESS / Xray / Sing-Box** (Reality, Trojan, Shadowsocks, VMess, Hysteria 2 с поддержкой подписок) и встроенный **Telegram MTProto Proxy**, работающий одновременно с WARP. Также есть встроенный чат сообщества, проверка скорости, раздельное туннелирование, полная адаптация под Android TV, темы с Circular Reveal анимацией и OTA-обновления.

[![Release v1.7.5.2](https://img.shields.io/badge/Release-v1.7.5.2-1d4ed8?style=for-the-badge&logo=github&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/tag/v1.7.5.2)
[![Сайт](https://img.shields.io/badge/Сайт-GitHub_Pages-111315?style=for-the-badge&logo=googlechrome&logoColor=white)](https://byedpirussia.github.io/byedpirussia/)
[![Telegram](https://img.shields.io/badge/Telegram-@ByedpiRussia-2CA5E0?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/ByedpiRussia)
[![License: MIT](https://img.shields.io/badge/License-MIT-34a853?style=for-the-badge)](LICENSE)

> **Отказ от ответственности (Disclaimer):** Данное ПО распространяется исключительно в ознакомительных и исследовательских целях. Разработчики не предоставляют собственные прокси-серверы, не собирают трафик и не несут ответственности за действия пользователей. **Пользователь самостоятельно несёт полную ответственность за использование приложения и соблюдение местного законодательства своей страны.**

---

## 📥 Скачать (Android v1.7.5.2)

[![Скачать Xray](https://img.shields.io/badge/APK-v1.7.5.2_(Xray)-1d4ed8?style=for-the-badge&logo=android&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5.2/ByeDPI-Russia-Android-v1.7.5.2-Xray.apk)
[![Скачать Sing-Box](https://img.shields.io/badge/APK-v1.7.5.2_(SingBox)-34a853?style=for-the-badge&logo=android&logoColor=white)](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5.2/ByeDPI-Russia-Android-v1.7.5.2-SingBox.apk)

- **[ByeDPI-Russia-Android-v1.7.5.2-Xray.apk](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5.2/ByeDPI-Russia-Android-v1.7.5.2-Xray.apk)** — сборка на ядре **Xray-core** (рекомендуется большинству пользователей).
- **[ByeDPI-Russia-Android-v1.7.5.2-SingBox.apk](https://github.com/byedpirussia/byedpirussia/releases/download/v1.7.5.2/ByeDPI-Russia-Android-v1.7.5.2-SingBox.apk)** — сборка на ядре **Sing-box**.
- Обе версии используют одну подпись и `applicationId` (`com.byedpifork.russia`) — можно обновляться поверх без потери настроек.
- В приложении работают **OTA-обновления по воздуху** — новые версии приходят автоматически.

Все новости, обсуждения и баг-репорты — в официальном Telegram-канале: **[t.me/ByedpiRussia](https://t.me/ByedpiRussia)** и на сайте **[byedpirussia.github.io/byedpirussia](https://byedpirussia.github.io/byedpirussia/)**.

---

## ✨ Что нового (v1.7.5.2)

- **Исключение для LAN в WARP:** переключатель прямо на главном экране — роутер, ПК, ТВ и устройства в Wi-Fi идут напрямую мимо туннеля (нативный `excludeRoute` на Android 13+ и маршрутизация публичных подсетей на Android 8–12).
- **Обновлённый встроенный чат сообщества:** капсульный выбор комнат (Общий, Помощь, Стратегии), аватары, асимметричные пузыри с группировкой, разделители дат, кнопка прокрутки вниз с бейджем и меню действий (BottomSheet).
- **Новогоднее оформление и поздравление:** кристальные 6-лучевые снежинки, морозный иней по углам, двухслойные сугробы с искрами, еловая гирлянда, нарядная ёлка, живой баннер обратного отсчёта на главной и полноэкранное поздравление с интерактивным салютом (открывается с 31 декабря).
- **Свои зеркала генератора WARP и параметры генерации:** 4 собственных зеркала, выбор **Русского IP (стандартно)** или **Иностранного IP (бета)**, полноценный стек **AWG 1.0–3.1** и переименование конфигов.
- **TG Proxy одновременно с WARP:** изолированный процесс `:tgproxy`, работает параллельно с WARP, ByeDPI и VLESS.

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
