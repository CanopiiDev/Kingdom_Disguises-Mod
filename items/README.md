# Items, bosses en oorlogshoorns (voorheen KingdomItems)

> Dit is de **items-module** van [Kingdom Opname Utilities](../README.md). Vroeger was het de losse plugin
> KingdomItems; nu zit het in `KingdomOpnameUtilities-<versie>.jar`. De bestanden staan in
> `plugins/KingdomOpnameUtilities/items/`.

Deze module (Paper 1.21.4 en 26.2) doet drie dingen:

- **Custom items** uit het server-resourcepack pakken via een menu of een command. Denk aan wapens, armor, bogen, eten en vissen.
- **Bosses en mobs** van MythicMobs oproepen via een menu of een command.
- **Oorlogshoorns**: goat horns die een geluid uit het resourcepack afspelen. Iedereen op de server hoort het even hard, waar hij ook staat.

## Installatie

1. Installeer `KingdomOpnameUtilities-<versie>.jar` (zie de [hoofd-README](../README.md)).
2. Voor de bosses heb je ook **MythicMobs** nodig. Bosses met een eigen 3D-model (het pack "NLG - Mobs") hebben daarnaast **ModelEngine** nodig. Zonder MythicMobs werkt de rest gewoon, alleen het bossmenu is dan grijs.
3. Spelers moeten het server-resourcepack hebben. Zonder pack zien ze een gewoon diamanten zwaard en horen ze bij een hoorn niets.

De jar bevat al een `items.yml` met de 469 items uit TheKingdomServer-pack v3.

Heb je al een `items.yml` van een eerdere versie? Dan werkt de plugin die bij het opstarten zelf bij:
nieuwe items komen erbij, en items die je nooit hebt aangepast krijgen de nieuwe waarden (of verdwijnen
als ze niet meer in de pack zitten). Items die je zelf hebt aangepast, verborgen of verwijderd blijven
zoals ze zijn. In de console staat dan bijvoorbeeld `items.yml updated: 51 new, 2 updated, 1 removed (meat)`.

## Commands

| Command | Wat het doet | Permissie |
|---|---|---|
| `/kitems` | Opent het menu: categorieën, oorlogshoorns, bosses | `kingdomitems.items` |
| `/kitems give <item> [speler] [aantal] [variant]` | Geeft een item, bijvoorbeeld `/kitems give excalibur` | `kingdomitems.items` |
| `/kitems search <tekst>` | Menu met zoekresultaten | `kingdomitems.items` |
| `/kitems list [categorie]` | Lijst in de chat | `kingdomitems.items` |
| `/kitems import` | Leest de packs in `plugins/KingdomOpnameUtilities/items/packs/` en maakt `items.yml` opnieuw | `kingdomitems.admin` |
| `/kitems reload` | Herlaadt `config.yml`, `items.yml` en `warhorns.yml` | `kingdomitems.admin` |
| `/kboss` | Menu met alle MythicMobs-mobs; klik = oproepen waar je kijkt | `kingdomitems.bosses` |
| `/kboss spawn <mob> [aantal]` | Roept een mob op bij het blok waar je naar kijkt | `kingdomitems.bosses` |
| `/kboss spawn <mob> <aantal> <wereld> <x> <y> <z>` | Op een vaste plek, ook vanuit de console of een command block | `kingdomitems.bosses` |
| `/kboss search <tekst>` / `/kboss list [tekst]` | Zoeken | `kingdomitems.bosses` |
| `/warhorn` | Menu met alle hoorns; klik = hoorn krijgen | `kingdomitems.warhorn.give` |
| `/warhorn give <hoorn> [speler]` | Geeft een hoorn | `kingdomitems.warhorn.give` |
| `/warhorn blow <hoorn> [wereld]` | Laat een hoorn klinken zonder item, bijvoorbeeld vanuit een command block | `kingdomitems.warhorn.blow` |
| `/warhorn list` | Lijst in de chat | `kingdomitems.warhorn.give` |

Aliassen:
- `/kitems`: `/kingdomitems`, `/citems`
- `/kboss`: `/kbosses`
- `/warhorn`: `/warhorns`, `/oorlogshoorn`

### In het menu

| Klik | Resultaat |
|---|---|
| Links | Eerste variant (meestal de diamanten versie) |
| Rechts | Tweede variant (meestal ijzer of goud) |
| Shift | 64 stuks |

### Permissies

`kingdomitems.warhorn.use` (een hoorn blazen met rechtsklik) staat standaard aan voor iedereen. Alle andere permissies zijn standaard alleen voor ops. `kingdomitems.admin` geeft alles.

## Oorlogshoorns

De hoorns staan in `plugins/KingdomOpnameUtilities/items/warhorns.yml`. Er staan er 15 klaar, één per koninkrijk plus *Ontwaakte Beest* en *Kerkklokken*. Ze gebruiken de geluiden `magicwands:horn.*` uit het pack.

```yaml
settings:
  scope: server          # server = iedereen online, world = alleen dezelfde wereld
  broadcast: title       # chat, actionbar, title of none
  sound-category: master # welke volumeschuif van de speler telt

horns:
  kazaar:
    name: "<dark_red>Oorlogshoorn van Kazaar"
    lore: ["<gray>Rechtsklik om te blazen"]
    sound: magicwands:horn.warhornkazaar
    volume: 1.0
    pitch: 1.0
    cooldown: 60          # seconden per speler
    broadcast: "<dark_red><player> blaast de oorlogshoorn van Kazaar!"
    # item-model: nlg:warhorn        # optioneel: eigen uiterlijk
    # custom-model-data: 1           # optioneel
```

Hoe het werkt:
- Het geluid wordt voor elke speler afgespeeld alsof het bij hemzelf klinkt. Afstand maakt dus niet uit.
- Het gewone goat-horn-geluid wordt onderdrukt.
- Een hoorn toevoegen: kopieer een blok, kies een geluid uit `assets/<namespace>/sounds.json` van het pack en doe `/kitems reload`.

## Items en het resourcepack

Het pack geeft custom items via `custom_model_data`. Excalibur is bijvoorbeeld een `diamond_sword` met waarde 1. `items.yml` legt vast welk item bij welke waarde hoort:

```yaml
items:
  excalibur:
    name: Excalibur          # naam op het item en in het menu (MiniMessage mag)
    category: weapon         # menugroep, zie 'categories' in config.yml
    model: custom/weapon/excalibur
    variants:
    - diamond_sword:1        # links-klik
    hidden: false            # true = niet in menu's en tab-completion
```

Komt er een nieuwe versie van het pack:

1. Zet de pack-zip(s) in `plugins/KingdomOpnameUtilities/items/packs/`. Ze worden op alfabetische volgorde gelezen; het laatste pack wint.
2. Doe `/kitems import`.

Namen, categorieën en `hidden` die je zelf hebt aangepast, blijven bewaard. ModelEngine-onderdelen van bosses worden overgeslagen; dat zijn geen items.

Voor ontwikkelaars: de standaard `items.yml` in de jar maak je opnieuw met

```bash
./gradlew :items:generateItems -Ppacks="/pad/naar/pack.zip"
```

Dat werkt ook `items-history.yml` bij. Daarmee weten bestaande servers welke items nieuw zijn en welke
oude waarden ze mogen vervangen. Commit beide bestanden samen.

Meerdere server-packs samenvoegen tot één pack: zie [`tools/pack-merger`](../tools/pack-merger/README.md).

## Bouwen

De module wordt gebouwd als onderdeel van de hele plugin; zie de hoofd-README.

## Getest

Getest op Paper 1.21.4 en 26.2 met MythicMobs 5.14, met twee bots:

- items geven (ook de tweede variant) en zoeken;
- het menu en de volgorde van de categorieën;
- de oorlogshoorn, gehoord door een speler op meer dan 4000 blokken afstand;
- de titel, de cooldown, en of een niet-op een hoorn kan blazen;
- `/warhorn blow` vanuit de console;
- bosses oproepen via command, console en menu.
