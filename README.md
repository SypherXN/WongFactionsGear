# WongFactionsGear

A single Paper plugin combining three formerly separate plugins:

- **CrazyEnchantments** (`sakura-custom` fork): custom enchantments.
- **GearSets**: armor set bonuses (`/gearsets`, `/gs`, config `sets.yml`).
- **DurabilityModifier**: armor durability scaling (`/durabilitymodifier`, config `durability.yml`).

PDC namespaces: `customenchantments` (clean break — legacy `crazyenchantments:*` item tags are ignored; root command is `/customenchantments`, permissions use `customenchantments.*`), `gearsets`, `durabilitymodifier`.
The plugin data folder is now `plugins/WongFactionsGear/`; move old CrazyEnchantments files there.

## Build

Place `SaberFactions.jar` in `libs/` (not redistributed), then run `./gradlew :paper:shadowJar`.
