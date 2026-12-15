## Internal changes 🔧
- Sword, axe, bow and armor damage bonuses now fold into one ordered per-hit calculation and are written to the damage event once, at the end of the HIGHEST listeners, instead of each handler rewriting the hit. Results are unchanged apart from a single 2-decimal rounding (was three). A Last Stand proc additionally commits the earlier lanes once before it grants Absorption/Resistance, so those lanes are not recomputed under the new effect.
- Crouch now reduces the hit's base damage by its share, like Savior, instead of scaling final damage back into base damage (which applied armor twice and could zero a hit).

## Bugs Fixed 🐛
- Fixes [#957](https://github.com/Crazy-Crew/CrazyEnchantments/issues/957)
- Fixed a few issues with support for claims.

Report bugs in this fork at https://github.com/SypherXN/WongFactionsGear/issues
