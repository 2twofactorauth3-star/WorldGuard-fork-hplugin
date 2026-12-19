# WorldGuardFork by hplugin

[![CodeFactor](https://www.codefactor.io/repository/github/2twofactorauth3-star/worldguard-fork-hplugin/badge)](https://www.codefactor.io/repository/github/2twofactorauth3-star/worldguard-fork-hplugin)
[![bStats](https://img.shields.io/bstats/servers/34427?label=bStats%20servers)](https://bstats.org/plugin/bukkit/WorldGuardFork/34427)

[English](#english) · [Русский](#русский)

WorldGuardFork is a region-focused WorldGuard 7.0.17 fork for Paper and Folia 1.21+.

## English

### About

This fork keeps WorldGuard's region protection, public integration API, and per-world blacklist while modernizing the plugin for current Paper servers. Legacy server fallbacks, unrelated utility commands, and obsolete compatibility code were removed.

The project focuses on configurable private regions, per-world defaults, MiniMessage output, clean configuration, and efficient region checks.

### Requirements

- Java 21
- Paper or Folia 1.21+
- WorldEdit 7.3.x

Spigot and Minecraft versions below 1.21 are intentionally unsupported.

### Main features

- Cuboid and polygonal protected regions
- Owners, members, parent regions, priorities, and flags
- Creation, redefinition, selection, removal, teleportation, loading, and saving
- Per-permission-group limits for region count and claim volume
- Optional automatic claim expansion on Y and X/Z axes
- Configurable particle visualization and selection lifetime
- Protection against removing the final owner
- Confirmation before adding an offline or unknown player
- `/rg list my` and `/rg list global` scopes
- Per-world defaults for new, existing, and global regions
- Wildcard world defaults with named-world overrides
- Configurable blocked-command categories and individual messages
- Russian and English locales
- MiniMessage with String and StringList values
- Chat, action bar, and title delivery modes
- Per-message cooldowns
- `{placeholder}` and `%placeholder%` syntax
- Paper Brigadier registration and completion
- Folia-aware scheduling
- Optimized session, query, and chunk caches
- Optimized per-world block and item blacklist with deny, allow, notify, log, tell, kick, and ban actions
- Optional explosion power, damage, fire, and dropped-item rules per source and world
- Flaming-projectile TNT ignition rules and a separate `mace` region flag
- Entry and exit command flags with player or console execution and player-name placeholders
- Anonymous bStats metrics under service ID `34427`

### Commands

The main command is `/region`; aliases are `/rg` and `/regions`.

| Command | Description |
| --- | --- |
| `/rg define <id> [owners...]` | Create a region from the WorldEdit selection |
| `/rg redefine <id>` | Replace region bounds |
| `/rg claim <id>` | Claim the current selection |
| `/rg select [id]` | Select a region in WorldEdit |
| `/rg info [id]` | Show interactive region information |
| `/rg list my [page]` | List the player's regions |
| `/rg list global [page]` | List all regions |
| `/rg flag <id> <flag> [value]` | Set or clear a flag |
| `/rg flags [id]` | Open the interactive flag list |
| `/rg setpriority <id> <priority>` | Change priority |
| `/rg setparent <id> [parent-id]` | Set or remove a parent |
| `/rg addowner <id> <players...>` | Add owners |
| `/rg removeowner <id> <players...>` | Remove owners |
| `/rg addmember <id> <players...>` | Add members |
| `/rg removemember <id> <players...>` | Remove members |
| `/rg remove <id>` | Remove a region |
| `/rg teleport <id>` | Teleport to a region |
| `/rg toggle-bypass [on\|off]` | Toggle region bypass |
| `/rg load [world]` | Reload region data |
| `/rg save [world]` | Save region data |
| `/wg reload` | Reload configuration and locales |

### Configuration

- `locale.yml` — active locale
- `config.yml` — global protection, particles, limits, and claim behavior
- `configWorld.yml` — per-world settings
- `explosions.yml` — optional explosion settings, disabled by default
- `regionDefaults.yml` — defaults for new, existing, and global regions
- `messages.yml` — player-facing messages
- `logs.yml` — console and diagnostic messages
- `worlds/<world>/blacklist.txt` — per-world block and item rules

On the first launch, set `locale: "en"` or `locale: "ru"` in `plugins/WorldGuard/locale.yml` and restart the server. Until then, WorldGuard remains enabled in API-compatible waiting mode, while region protection and gameplay listeners stay inactive.

`regionDefaults.yml` supports a `*` fallback and named world sections such as `spawn`. Message values accept either one string or a list of strings.

`explosions.yml` separates terrain destruction power from entity damage. After enabling the module, the bundled profiles multiply TNT, TNT minecart, creeper, and wither destruction power by 1.5 while keeping explosion damage unchanged. Profiles inherit from `settings.types` and can be overridden under `settings.worlds`. Existing WorldGuard restrictions and world game rules still apply. Dropped-item protection is also available independently through `ignition.blockExplosionItemDamage` in the main and world configurations.

Set `/rg flag <region> entry-command spawn` to run `/spawn` as each player entering the region. A leading slash is optional. The player's permissions and command preprocessing restrictions apply. Region priorities, parent flags, and flag groups are respected. Execution is deferred until after the transition and requires the player to remain in the destination territory. Walking within that territory, joining the server, reloading settings, and cancelled transitions do not run the command. Entering another region with the same command runs it again. On `__global__`, the command also runs when returning to unclaimed territory. Clear the flag with `/rg flag <region> entry-command`.

`exit-command` runs as the departing player. `entry-console-command` and `exit-console-command` run as the server console. All four flags replace both `%player%` and `{player}` with the triggering player's account name, including in command arguments. Exit commands use the source territory's flags and are processed before entry commands. Console commands have console permissions and use the global scheduler on Folia. These flags apply to territory transitions, not disconnecting from the server.

```text
/rg flag arena entry-command warp pvp
/rg flag arena exit-command spawn
/rg flag arena entry-console-command say %player% entered the arena
/rg flag arena exit-console-command say {player} left the arena
```

Grant `worldguard.command-flags` only to trusted administrators. Players need it in addition to the usual region flag permissions to set any of the four command flags. It defaults to operators.

### Spawn portals

The global `config.yml` includes the following defaults. They also apply when updating an existing configuration.

```yaml
settings:
  spawnPortals:
    enable: true
    worlds:
      - spawn
    nether:
      destination: world_nether
    end:
      destination: world_the_end
```

In the listed source worlds, players entering Nether or End portals travel to the corresponding world's spawn area. Replacing the source map or moving its portals leaves the routes intact. The destination must be loaded with the corresponding dimension type and region protection active.

WorldGuard checks up to 7 blocks along X and Z and 32 blocks vertically around the destination spawn. Keep a solid landing with two air blocks above it inside the border, outside claims with owners or members, and open to non-members. No portal or platform is built. If no safe landing is available, the player stays in the source world. Other worlds keep their normal portal behavior and `regions.netherPortalProtection` remains in effect. Use `/wg reload` after changing the settings.

### Build

```bash
./gradlew build
```

On Windows:

```powershell
.\gradlew.bat build
```

Artifacts are written to `build/libs`.

### Metrics

bStats starts automatically and reports only standard anonymous platform statistics. The standard server-wide bStats opt-out remains available in `plugins/bStats/config.yml`, as required by the bStats terms.

### License

WorldGuard and these modifications are distributed under LGPL-3.0-or-later. See [LICENSE.txt](LICENSE.txt). The JAR and source distribution include the license.

Upstream: [EngineHub/WorldGuard](https://github.com/EngineHub/WorldGuard)

---

## Русский

### О проекте

WorldGuardFork — переработанный WorldGuard 7.0.17 для защиты регионов на современных серверах Paper и Folia 1.21+. Публичный API интеграций и blacklist для каждого мира сохранены, а устаревшие fallback-ветки, посторонние команды и ненужный совместимый код удалены.

Основные цели проекта — удобные приваты, отдельные правила миров, современный MiniMessage, понятные конфиги и быстрые проверки регионов.

### Требования

- Java 21
- Paper или Folia 1.21+
- WorldEdit 7.3.x

Spigot и версии Minecraft ниже 1.21 намеренно не поддерживаются.

### Основные возможности

- Кубические и полигональные регионы
- Владельцы, участники, родители, приоритеты и флаги
- Создание, переопределение, выделение, удаление, телепортация, загрузка и сохранение
- Лимиты количества и объёма регионов по группам прав
- Автоматическое расширение привата по Y и при необходимости по X/Z
- Настраиваемые частицы и время жизни выделения
- Запрет удаления последнего владельца
- Подтверждение добавления офлайн-игрока
- Режимы `/rg list my` и `/rg list global`
- Отдельные стандарты новых, существующих и глобальных регионов для каждого мира
- Общие правила `*` и переопределения именованных миров
- Категории запрещённых команд с отдельными сообщениями
- Русская и английская локализации
- MiniMessage и значения String/StringList
- Вывод в чат, action bar и title
- Кулдауны отдельных сообщений
- Плейсхолдеры `{placeholder}` и `%placeholder%`
- Команды и автодополнение через Paper Brigadier
- Поддержка планировщика Folia
- Оптимизированные кэши сессий, запросов и чанков
- Оптимизированный blacklist блоков и предметов для каждого мира с действиями deny, allow, notify, log, tell, kick и ban
- Отдельная настройка силы взрывов, урона, огня и защиты выпавших предметов по источникам и мирам
- Правила поджигания TNT горящими снарядами и отдельный флаг региона `mace`
- Команды входа и выхода от лица игрока или консоли с подстановкой ника
- Анонимная статистика bStats с ID `34427`

### Команды

Основная команда — `/region`, псевдонимы — `/rg` и `/regions`.

| Команда | Описание |
| --- | --- |
| `/rg define <id> [owners...]` | Создать регион из выделения WorldEdit |
| `/rg redefine <id>` | Заменить границы региона |
| `/rg claim <id>` | Заприватить выделение |
| `/rg select [id]` | Выделить регион в WorldEdit |
| `/rg info [id]` | Показать интерактивную информацию |
| `/rg list my [page]` | Показать регионы игрока |
| `/rg list global [page]` | Показать все регионы |
| `/rg flag <id> <flag> [value]` | Установить или удалить флаг |
| `/rg flags [id]` | Открыть интерактивный список флагов |
| `/rg setpriority <id> <priority>` | Изменить приоритет |
| `/rg setparent <id> [parent-id]` | Назначить или удалить родителя |
| `/rg addowner <id> <players...>` | Добавить владельцев |
| `/rg removeowner <id> <players...>` | Удалить владельцев |
| `/rg addmember <id> <players...>` | Добавить участников |
| `/rg removemember <id> <players...>` | Удалить участников |
| `/rg remove <id>` | Удалить регион |
| `/rg teleport <id>` | Телепортироваться в регион |
| `/rg toggle-bypass [on\|off]` | Переключить обход защиты |
| `/rg load [world]` | Перезагрузить регионы |
| `/rg save [world]` | Сохранить регионы |
| `/wg reload` | Перезагрузить конфиги и локализации |

### Конфигурация

- `locale.yml` — выбор языка
- `config.yml` — защита, частицы, лимиты и создание регионов
- `configWorld.yml` — настройки отдельных миров
- `explosions.yml` — дополнительные настройки взрывов; модуль по умолчанию выключен
- `regionDefaults.yml` — стандарты новых, существующих и глобальных регионов
- `messages.yml` — сообщения игрокам
- `logs.yml` — сообщения консоли и диагностики
- `worlds/<мир>/blacklist.txt` — правила блоков и предметов отдельного мира

При первом запуске укажите `locale: "ru"` или `locale: "en"` в `plugins/WorldGuard/locale.yml` и перезапустите сервер. До выбора языка WorldGuard остаётся включённым в совместимом с API режиме ожидания, но защита регионов и игровые слушатели не работают.

В `regionDefaults.yml` ключ `*` задаёт общий шаблон, а секции вроде `spawn` переопределяют его для конкретного мира. Сообщения поддерживают одну строку и список строк.

В `explosions.yml` сила разрушения территории настраивается отдельно от урона сущностям. После включения модуля стандартные профили увеличивают силу разрушения TNT, вагонеток с TNT, криперов и визера в 1,5 раза, сохраняя прежний урон взрыва. Общие профили задаются в `settings.types`, переопределения миров — в `settings.worlds`. Запреты WorldGuard и игровые правила мира сохраняют силу. Защиту выпавших предметов можно независимо настроить через `ignition.blockExplosionItemDamage` в главном и мировом конфигах.

Команда `/rg flag <регион> entry-command spawn` задаёт выполнение `/spawn` от лица входящего игрока. Начальный слеш необязателен. Сохраняются права игрока и запреты обработки команд; учитываются приоритеты регионов, родители и группы флага. Команда запускается после перехода, если игрок остался в территории назначения. Шаги внутри территории, подключение к серверу, перезагрузка настроек и отменённые переходы её не запускают. Вход в соседний регион с такой же командой запускает её снова. На `__global__` команда также выполняется при возвращении на свободную территорию. Удалить настройку можно через `/rg flag <регион> entry-command`.

`exit-command` выполняется от лица выходящего игрока. `entry-console-command` и `exit-console-command` выполняются от консоли сервера. Во всех четырёх флагах `%player%` и `{player}` заменяются на ник вызвавшего переход игрока, в том числе в аргументах команды. Команды выхода берутся из покидаемой территории и обрабатываются перед командами входа. У консольных команд права консоли; на Folia они запускаются через глобальный планировщик. Выход означает переход за границу территории, а не отключение от сервера.

```text
/rg flag arena entry-command warp pvp
/rg flag arena exit-command spawn
/rg flag arena entry-console-command say %player% вошёл на арену
/rg flag arena exit-console-command say {player} вышел с арены
```

Выдавайте `worldguard.command-flags` только доверенным администраторам. Для настройки любого из четырёх флагов игроку требуется это право вместе с обычными правами на флаги региона. По умолчанию оно есть у операторов.

### Порталы на спавне

В глобальном `config.yml` действуют следующие значения по умолчанию. При обновлении они добавляются и в существующий конфиг.

```yaml
settings:
  spawnPortals:
    enable: true
    worlds:
      - spawn
    nether:
      destination: world_nether
    end:
      destination: world_the_end
```

В перечисленных мирах порталы Нижнего мира и Края переносят игроков к спавну соответствующего измерения. При замене карты с тем же именем мира и при перемещении порталов настройки сохраняются. Целевой мир должен быть загружен, иметь соответствующий тип измерения и включённую защиту регионов.

WorldGuard ищет выход в пределах 7 блоков по X и Z и 32 блоков по высоте от спавна целевого мира. Для выхода нужна твёрдая площадка с двумя блоками воздуха над ней внутри границы мира, вне приватов с владельцами или участниками. Вход для посторонних должен быть разрешён. Портал и платформа не создаются. Если безопасного места нет, игрок остаётся в исходном мире. В остальных мирах действует обычная механика порталов, защита `regions.netherPortalProtection` сохраняется. Изменения настроек применяются через `/wg reload`.

### Сборка

```powershell
.\gradlew.bat build
```

Готовые файлы создаются в `build/libs`.

### Метрики

bStats запускается автоматически и отправляет только стандартную анонимную статистику платформы. Обязательное глобальное отключение bStats для владельца сервера остаётся доступно в `plugins/bStats/config.yml`.

### Лицензия

WorldGuard и изменения распространяются по LGPL-3.0-or-later. См. [LICENSE.txt](LICENSE.txt). Лицензия включается в JAR и архив исходников.

Оригинальный проект: [EngineHub/WorldGuard](https://github.com/EngineHub/WorldGuard)
