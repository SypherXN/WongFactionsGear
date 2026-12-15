# WongFactionsGear

A single Paper plugin combining three formerly separate plugins:

- **CustomEnchantments** (`sakura-custom` fork): custom enchantments.
- **GearSets**: armor set bonuses (`/gearsets`, `/gs`, config `sets.yml`).
- **DurabilityModifier**: armor durability scaling (`/durabilitymodifier`, config `durability.yml`).

Custom Enchantments uses `/customenchantments` (alias `/ce`) and permissions under `customenchantments.*`.
Its PDC namespace is `customenchantments`; GearSets and DurabilityModifier keep their own namespaces.
Item tags from the old namespace and the pre-rename custom enchantment, dust, and scroll tags are not migrated or read.

The plugin data folder is `plugins/WongFactionsGear/`. On first start the plugin copies configuration from the legacy standalone plugin if the new folder is empty. In existing `Tinker.yml` files, rename the custom enchantment section to `Tinker.Custom-Enchantments`; the plugin reads the old section if the new one is absent.

## Build

Place `SaberFactions.jar` in `libs/` (not redistributed), then run `./gradlew :paper:shadowJar`.
