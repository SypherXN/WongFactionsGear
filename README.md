# WongFactionsGear

A single Paper plugin combining three formerly separate plugins:

- **CustomEnchantments** (`sakura-custom` fork): custom enchantments.
- **GearSets**: armor set bonuses (`/gearsets`, `/gs`, config `sets.yml`).
- **DurabilityModifier**: armor durability scaling (`/durabilitymodifier`, config `durability.yml`).

Custom Enchantments uses `/customenchantments` (alias `/ce`) and permissions under `customenchantments.*`.
Its PDC namespace is `customenchantments`; GearSets and DurabilityModifier keep their own namespaces.
Item tags from the old namespace and the pre-rename custom enchantment, dust, and scroll tags are not migrated or read.

The plugin data folder is `plugins/WongFactionsGear/`. On first start the plugin copies configuration from the legacy standalone plugin if the new folder is empty. In existing `Tinker.yml` files, rename the custom enchantment section to `Tinker.Custom-Enchantments`; the plugin reads the old section if the new one is absent.

## Documentation

- [Enchantment Reference](docs/enchantments.md) — all 178 enchantments (including fork additions such as `Bait`, `Auto Reel`, `Hook`, `Trophy`, `Curse`, `Virus`, `Wade`, `Bulwark`, `Blight`, `Cauterize`, `Feign Death`, and `Plague Carrier`).
- [Damage Calculations](docs/damage-calculations.md) & [Calculation Flow](docs/calculation-flow.md) — ordered hit pipeline and shared caps.
- [GearSets](docs/gearsets.md) & [DurabilityModifier](docs/durability-modifier.md) — armor set bonuses and durability scaling.
- [Combat Simulator](docs/combat-sim.md) — headless duel simulator (`./gradlew :paper:simulate`) and balance probes (`./gradlew :paper:probe`).
- [Reusable Modules](docs/reusable-modules.md) — shared mechanics and building blocks for new enchantments and features.
- [Changelog](changelog.md) — recent fork changes.

## Build

Place `SaberFactions.jar` in `libs/` (not redistributed), then run `./gradlew :paper:shadowJar`.
