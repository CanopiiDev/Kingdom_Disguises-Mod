# Kingdom Opname Utilities

**Made by Damerion. Credits: NOG.**

Eén Paper-plugin met alles wat je nodig hebt om op de Kingdom-server opnames te maken:

| Onderdeel | Wat het doet | Commands | Uitleg |
|---|---|---|---|
| **Disguises** | Skin, naam, nametag en tab-naam van een speler veranderen zonder opnieuw in te loggen. Met presets en een skin-bibliotheek. | `/kdis` | [disguises/README.md](disguises/README.md) |
| **NPCs** | Jezelf opnemen en laten naspelen door een NPC die eruitziet als een echte speler. Met scènes met meerdere NPC's, menigtes (crowds), TNT/explosies die bij het stoppen worden teruggezet, en sequences. Werkt met WorldGuard. | `/knpc` | [npcs/README.md](npcs/README.md) |
| **Items** | Custom items uit het resourcepack via een menu, MythicMobs-bosses oproepen, en oorlogshoorns die de hele server hoort. | `/kitems`, `/kboss`, `/warhorn` | [items/README.md](items/README.md) |

`/kou` laat de versie zien, de credits en welke onderdelen aan staan.

Getest op deze versies:

| Minecraft | Java |
|---|---|
| Paper 1.21.4 | 21+ |
| Paper 26.2 | 25+ |

## Installatie

1. Download `KingdomOpnameUtilities-<versie>.jar`. Je vindt hem op het tabblad **Actions** → de laatste geslaagde **Build** → artifact **KingdomOpnameUtilities**. Bij een `v*`-tag staat hij ook onder **Releases**.
2. Zet de jar in `plugins/`. **Haal `KDisguises.jar`, `KingdomNPCs.jar` en `KingdomItems.jar` weg** als die er nog staan.
3. Start de server.

Optioneel:
- **MythicMobs** voor de bosses. Bosses met een eigen 3D-model hebben ook **ModelEngine** nodig.
- **ModelEngine** ook voor `/kdis mob` (spelers vermommen als een model of boss).
- Het server-resourcepack, voor de custom items en de geluiden van de hoorns. Meerdere packs samenvoegen kan met [`tools/pack-merger`](tools/pack-merger/README.md).

### Mappen

```
plugins/KingdomOpnameUtilities/
├── config.yml      onderdelen aan/uit
├── disguises/      config.yml, messages.yml, data/ (skins, groepen, presets), uploads/
├── npcs/           config.yml, sequences.yml, animations.yml, npcs.json, recordings/, scenes.yml
└── items/          config.yml, items.yml, warhorns.yml, packs/
```

Gebruikte je eerst de losse plugins? Dan worden `plugins/KDisguises`, `plugins/KingdomNPCs` en `plugins/KingdomItems` bij de eerste start gekopieerd naar deze mappen. Je skins, NPC's, opnames en items blijven dus bewaard. De oude mappen blijven staan; je mag ze daarna weggooien.

Staat er nog een oude jar naast deze plugin? Dan start dat onderdeel niet en staat er in de console welke jar je moet weghalen. De andere onderdelen werken gewoon.

### Onderdelen uitzetten

In `plugins/KingdomOpnameUtilities/config.yml`:

```yaml
modules:
  disguises: true
  npcs: true
  items: true
```

Na een wijziging moet je de server herstarten. Lukt het starten van een onderdeel niet, dan gaat alleen dat onderdeel uit.

### Permissies

| Permissie | Geeft |
|---|---|
| `kingdomopname.admin` | Alles (standaard: ops) |
| `kdisguise.*` | Disguises, zie [disguises/README.md](disguises/README.md#permissions) |
| `kingdomnpcs.*` | NPC's, zie [npcs/README.md](npcs/README.md) |
| `kingdomitems.*` | Items, bosses en hoorns, zie [items/README.md](items/README.md#permissies) |

## Bouwen

Je hebt JDK 21 en JDK 25 nodig. Gradle kan ze zelf downloaden.

```bash
./gradlew build
```

- De jar komt in `build/libs/KingdomOpnameUtilities-<versie>.jar`.
- `build` draait ook alle unit-tests en controleert of alles compileert tegen de Paper 26.2-API.
- Vindt Gradle de JDK's niet? Geef ze dan mee met `-Porg.gradle.java.installations.paths=/pad/jdk21,/pad/jdk25`.

| Project | Map | Inhoud |
|---|---|---|
| `:api` | `api/` | `KingdomModule`, de basis van elk onderdeel |
| `:disguises:common`, `:disguises:nms:*` | `disguises/` | Disguises plus de packet-adapters voor 1.21.4 en 26.2 |
| `:npcs:core`, `:npcs:nms:*` | `npcs/` | NPC's plus de packet-adapters voor 1.21.4 en 26.2 |
| `:items` | `items/` | Items, bosses en oorlogshoorns |
| `:plugin` | `plugin/` | De hoofdklasse, `plugin.yml` en de jar met alles erin |

End-to-end-tests met mineflayer-bots tegen een echte server staan in [`tools/e2e/`](tools/e2e/run-all.sh). Draai ze met `tools/e2e/run-all.sh <server-map> <poort> <java>` (eerst `npm install` in die map).

GitHub Actions (`.github/workflows/build.yml`) bouwt en test elke push en pull request en uploadt de jar als artifact **KingdomOpnameUtilities**. Bij een tag zoals `v1.0.0` komt de jar ook in een GitHub-release.
