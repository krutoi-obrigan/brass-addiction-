# Brass Addiction — Minecraft 1.20.1 / Fabric

Серверная логика и клиентские экранные эффекты. Java 17, Yarn mappings.

## Реализовано

- Сервер хранит `addiction`, `amnesia`, таймер латунного сброса и таймеры эффектов в `PersistentState` по UUID.
- Первый вход: addiction = 0, amnesia = 100. При первом входе предупреждение на 50 амнезии не показывается, потому что значение уже стартует со 100.
- Только латунь, реально выданная рецептом через Basin Create, получает скрытый NBT-маркер. Когда такой слиток попадает в инвентарь игрока (вручную или через автоматизацию), оба параметра обнуляются и запускается 12 000 тиков таймера. Обычная, найденная и старая латунь не срабатывает.
- После таймера сначала растёт amnesia, затем addiction; каждая шкала от 0 до 100 занимает 50 минут.
- При росте amnesia до 50 после сброса один раз показывается `а как я делал латунь?`.
- При addiction > 20 и <= 50 сервер периодически накладывает Slowness V (amplifier 4) на 20 тиков.
- При addiction > 50 периодически накладывается один случайный короткий эффект: Nausea, Weakness или Mining Fatigue; отдельно проигрывается случайный voice_1...voice_5 только конкретному игроку.
- Клиент принимает пакет `brassaddiction:player_data`: float addiction, float amnesia, VarInt brassCooldownTicks.
- HUD рисует случайные мысли 3–4 секунды. Первая стадия — редко и спокойно; вторая — чаще, крупнее, с дрожанием и миганием.
- ПКМ по `create:basin` заблокирован, когда addiction > 70 или amnesia > 70.
- Mixin `BasinBrassOutputMixin` помечает результат Create Basin при реальной выдаче (не при симуляции). Метка сохраняется при перемещении через воронки, трубы, ленты, сундуки и выбрасывании в мир. При попадании в инвентарь игрока метка удаляется, а сброс срабатывает один раз.

## Важное про NBT-маркер

Используется временный custom NBT compound `brassaddiction` с флагом `basin_output`.

- Помечается только реальный результат, который Basin принимает через `acceptOutputs(..., simulate=false)`.
- Пока слиток находится в автоматизации/сундуке/на земле, метка сохраняется.
- Когда помеченный слиток обнаруживается в инвентаре игрока, метка удаляется и запускается сброс.
- Удаление метки позволяет слитку снова объединяться в обычные стаки с непомеченной латунью.
- Обычные слитки, старые запасы и латунь из других источников сброс не запускают.

Проверка попадания в инвентарь выполняется в конце серверного тика. Если помеченный слиток появился и был удалён из инвентаря до конца того же тика, он может не быть засчитан.

Mixin рассчитан на `BasinBlockEntity.acceptOutputs` из Create Fabric 6.0.8.1+build.1744 для Minecraft 1.20.1. Архив содержит зависимость Create в Gradle, чтобы Mixin компилировался с классами Create.

## Звуки

`BrassSounds` регистрирует пять `SoundEvent`, `assets/brassaddiction/sounds.json` уже создан. Добавь собственные аудиофайлы:

```text
src/main/resources/assets/brassaddiction/sounds/voice_1.ogg
src/main/resources/assets/brassaddiction/sounds/voice_2.ogg
src/main/resources/assets/brassaddiction/sounds/voice_3.ogg
src/main/resources/assets/brassaddiction/sounds/voice_4.ogg
src/main/resources/assets/brassaddiction/sounds/voice_5.ogg
```

Файлы `.ogg` в архив не включены, поскольку сами записи не предоставлены. Без них игровые звуковые события будут зарегистрированы, но аудио для них отсутствует.

## Сборка

Требуется JDK 17 и Gradle 8.x:

```bash
gradle build
```

JAR: `build/libs/brassaddiction-1.2.0.jar` (имя зависит от `mod_version` в `gradle.properties`).

## Пакет данных

Идентификатор: `brassaddiction:player_data`.
Порядок: `float addiction`, `float amnesia`, `VarInt brassCooldownTicks`.
