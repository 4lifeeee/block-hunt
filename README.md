# Block Hunt by 4life

[![Minecraft Java 1.21.1](https://img.shields.io/badge/Minecraft%20Java-1.21.1-4B8037)](https://www.minecraft.net/)
[![Fabric](https://img.shields.io/badge/Mod%20loader-Fabric-DBD0B4)](https://fabricmc.net/)
[![Java 21](https://img.shields.io/badge/Java-21-E87438)](https://adoptium.net/temurin/releases/?version=21)
[![MIT license](https://img.shields.io/badge/License-MIT-5675B4)](LICENSE)
[![GitHub Release](https://img.shields.io/github/v/release/4lifeeee/block-hunt?label=GitHub%20Release)](https://github.com/4lifeeee/block-hunt/releases/latest)

Block Hunt is a competitive survival minigame for Minecraft Java Edition. At the start of each round, every player gets the same three random targets. Find a way to get all three into your inventory before anyone else does.

[Download the latest release](https://github.com/4lifeeee/block-hunt/releases/latest) · [Changelog](CHANGELOG.md) · [Русская версия](#на-русском)

## How a round works

1. The organizer selects at least two connected players and confirms the inventory reset. **Starting a round permanently clears the selected players' inventories.** Players start near the organizer in Survival with restored health and hunger.
2. Players have a five-second countdown. When it ends, the timer starts and everyone sees the same three targets in the same order.
3. Mine, craft, trade, explore or take items from other players. A target counts while it is in your personal inventory. Dropping, spending or handing it over removes your progress for that target.
4. The first player to hold all three wins. Players who meet the condition in the same server tick share the win. The server records the result and announces it to the participants.
5. Death drops your items and you stay in the round after respawning. Reconnecting restores participation in an ongoing round. Anyone joining after the start waits for the next round.

### Difficulty and round options

| Difficulty | How targets are chosen |
| --- | --- |
| Easy | Three common targets from the Easy pool, such as dirt, torches or bread. |
| Normal | Three targets from the Normal pool, such as a compass, bucket or bookshelf. This is the default. |
| Hard | Three targets from the Hard pool, such as diamonds, obsidian or an enchanting table. |
| Extreme | Three rare targets from the Extreme pool, such as elytra, a nether star or a netherite ingot. |
| Mixed | One Easy, one Normal and one Hard target. |

**PvP** is on by default and can be turned off between participants. The optional **tracker compass** is off by default. It points toward the nearest living opponent in the same dimension and never counts as a target compass. The organizer can stop a round or request a rematch with a different set of targets.

### HUD and organizer menu

The HUD shows the timer and your three target icons at the top. A green check marks a target you currently hold. The table on the right shows participants, progress out of three and wins. When a player obtains a target, the round chat names the player and item in each recipient's game language. Block Hunt includes English and Russian translations.

The organizer uses `/blockhunt` to open the setup menu, select participants, choose a difficulty, toggle PvP or the compass, view wins, and start, stop or restart a round. Starting and restarting require confirmation.

### Commands

| Command | What it does |
| --- | --- |
| `/blockhunt` | Opens the organizer menu. |
| `/blockhunt start` | Requests confirmation to start and clear inventories. |
| `/blockhunt start confirm` | Confirms a pending start request. |
| `/blockhunt stop` | Ends the current round. |
| `/blockhunt restart` | Requests confirmation for a rematch with a different goal set. |
| `/blockhunt restart confirm` | Confirms a pending rematch request. |
| `/blockhunt difficulty <easy\|normal\|hard\|extreme\|mixed>` | Chooses the difficulty between rounds. |
| `/blockhunt pvp <on\|off>` | Enables or disables PvP between participants during a round. |
| `/blockhunt compass <on\|off>` | Enables or disables the opponent tracker between rounds. |
| `/blockhunt resetstats` | Clears saved win totals for this world. |
| `/blockhunt help` | Shows the command list. |

The LAN world owner can organize a game with cheats off. On a dedicated server, the organizer needs operator permission level 2 or higher. In-game organizers can use the menu and the start or restart commands. Any player can use `/blockhunt help`.

## Requirements and installation

- **Minecraft Java Edition 1.21.1**
- **Fabric Loader 0.20.1** or a newer compatible version
- [**Fabric API 0.116.18+1.21.1**](https://www.curseforge.com/minecraft/mc-mods/fabric-api/files/9527610) or a newer compatible build for Minecraft 1.21.1
- **Java 21** and at least two players

1. Create a Minecraft 1.21.1 Fabric profile in your launcher, or set up a Fabric 1.21.1 dedicated server.
2. Download `block-hunt-1.0.0.jar` from [GitHub Releases](https://github.com/4lifeeee/block-hunt/releases/latest) and put it in that instance's `mods` folder alongside Fabric API.
3. Use the same JAR on the host or server and on every participating client. The file is the same on macOS and Windows. Replace any previous Block Hunt JAR when updating.

[Random All by 4life](https://github.com/4lifeeee/random-all) is optional.

### Open a world to LAN

1. Open a single-player world in the modded profile. Press **Esc**, choose **Open to LAN**, then **Start LAN World**.
2. On the same local network, have friends open **Multiplayer** in their modded profiles and join the LAN world. If it is not listed, use **Direct Connection** with the host's local IP address and the port shown in the host's chat.
3. As the world owner, run `/blockhunt`, select at least two players, then start the round and confirm the inventory reset.

### Configuration and saved data

The server creates `config/blockhunt/item_pools.json` on first launch. Each regular pool needs at least three valid, distinct items. A regular pool needs at least four distinct items to supply a different set for a rematch in the same difficulty. Mixed draws from Easy, Normal and Hard. Settings and win totals are stored in the world save at `data/blockhunt.json`.

## Build from source

Use a Java 21 JDK and the included Gradle Wrapper.

```sh
git clone https://github.com/4lifeeee/block-hunt.git
cd block-hunt
./gradlew clean build
```

On Windows PowerShell, run `.\gradlew.bat clean build`. The installable file is `build/libs/block-hunt-1.0.0.jar`.

The Gradle build runs six unit tests for goal selection, Mixed difficulty, invalid pools and rematches. The separate `bash scripts/test-lan.sh` scenario exercises the LAN round with real Minecraft clients using local test profiles in a desktop session. To also exercise Random All, pass its JAR as the script's first argument. GitHub Actions builds and tests the project on Linux and Windows.

## Credits and license

Block Hunt by 4life is by **4life** and released under the [MIT License](LICENSE). OpenAI Codex assisted with implementation, automated testing, documentation and release preparation.

## На русском

**Block Hunt by 4life** — соревновательная мини-игра для Minecraft Java Edition. Всем участникам выпадают одинаковые три случайные цели. Побеждает тот, у кого первым оказываются в личном инвентаре все три предмета. Если несколько игроков успели за один серверный тик, победа общая.

### Игра и интерфейс

Организатор выбирает минимум двух игроков и подтверждает очистку их инвентарей. Игроки начинают рядом с ним в режиме выживания, с восстановленными здоровьем и сытостью. После пятисекундного отсчёта открываются цели и запускается таймер. Предметы можно добывать, крафтить, получать через торговлю и забирать у соперников. Если цель потеряна, потрачена или передана, она перестаёт засчитываться. После смерти вещи выпадают, а игрок остаётся в раунде. Переподключение к тому же раунду сохраняет участие.

Доступны сложности **Easy**, **Normal** (по умолчанию), **Hard** и **Extreme**. В каждой игре выбираются три предмета из своего списка. **Mixed** даёт по одной цели из Easy, Normal и Hard. PvP изначально включено. По желанию можно включить компас, который указывает на ближайшего живого соперника в том же измерении. Такой компас сам не считается целью.

В HUD сверху видны таймер и три цели, справа — участники, прогресс и победы. Когда игрок получает цель, в чате появляется его ник и название предмета на языке клиента. Через меню организатора можно выбрать участников и настройки, запустить, остановить раунд или начать реванш.

### Команды

| Команда | Действие |
| --- | --- |
| `/blockhunt` | Открыть меню организатора. |
| `/blockhunt start` | Запросить запуск с очисткой инвентарей. |
| `/blockhunt start confirm` | Подтвердить запрос на запуск. |
| `/blockhunt stop` | Остановить раунд. |
| `/blockhunt restart` | Запросить реванш с новым набором целей. |
| `/blockhunt restart confirm` | Подтвердить запрос на реванш. |
| `/blockhunt difficulty <easy\|normal\|hard\|extreme\|mixed>` | Выбрать сложность между раундами. |
| `/blockhunt pvp <on\|off>` | Включить или выключить PvP между участниками. |
| `/blockhunt compass <on\|off>` | Включить или выключить компас между раундами. |
| `/blockhunt resetstats` | Сбросить счёт побед для этого мира. |
| `/blockhunt help` | Показать список команд. |

### Установка и LAN

1. Нужны **Minecraft Java Edition 1.21.1**, **Java 21**, **Fabric Loader 0.20.1** и [**Fabric API 0.116.18+1.21.1**](https://www.curseforge.com/minecraft/mc-mods/fabric-api/files/9527610). Подходят и более новые совместимые версии загрузчика и API для Minecraft 1.21.1.
2. Скачайте `block-hunt-1.0.0.jar` из [релизов GitHub](https://github.com/4lifeeee/block-hunt/releases/latest). Положите его вместе с Fabric API в папку `mods` у хоста или сервера и каждого участника. Для macOS и Windows используется один JAR.
3. Хост открывает одиночный мир и выбирает **Открыть для сети** в меню паузы. Друзья подключаются через **Сетевая игра** или напрямую по локальному IP и порту из чата хоста.
4. Владелец мира выполняет `/blockhunt`, выбирает игроков и подтверждает запуск. На выделенном сервере для управления нужны права оператора уровня 2 или выше.

Для сборки установите JDK 21 и выполните `./gradlew clean build` на macOS или Linux либо `.\gradlew.bat clean build` в PowerShell. Готовый файл находится в `build/libs/block-hunt-1.0.0.jar`.

Автор — **4life**. Лицензия — [MIT](LICENSE). OpenAI Codex помогал с реализацией, автоматическими тестами, документацией и подготовкой релиза.
