# Pack merger: meerdere server-packs samenvoegen tot één pack

`merge_packs.py` voegt meerdere Minecraft-resourcepacks samen tot één `.zip`. Het doet dat op
dezelfde manier als Minecraft packs op elkaar stapelt. Je hebt alleen Python 3 nodig, geen andere
programma's.

## Stap voor stap

1. **Haal de packs op.** Je hebt elk pack nodig als `.zip` of als uitgepakte map.
   - Van de server zelf: de downloadlinks staan in `server.properties` of in de config van de
     plugin die de packs verstuurt.
   - Uit je eigen Minecraft: `.minecraft/downloads/` (sinds 1.20.3) of
     `.minecraft/server-resource-packs/`. De bestanden heten daar naar hun SHA-1-hash.
2. **Bepaal de volgorde.** Zet de packs van **laagste naar hoogste prioriteit**, dus hetzelfde als
   in het resourcepackscherm van onder naar boven. Bevatten twee packs hetzelfde bestand, dan wint
   het pack dat later in de lijst staat.
3. **Voer het script uit:**

   ```bash
   python3 merge_packs.py -o TheKingdomServer-alles.zip --drop '*.bbmodel' \
       "NLG - Mobs.zip" "Overig.zip" "ItemSkins.zip"
   ```

   - `--drop '*.bbmodel'` laat Blockbench-bronbestanden weg. Minecraft gebruikt die niet, en ze
     maken het pack alleen groter. Je kunt `--drop` vaker gebruiken.
   - `--description "..."` zet een eigen beschrijving in `pack.mcmeta`.
4. **Lees de uitvoer.**
   - `conflict:` betekent dat twee packs een **verschillend** bestand op dezelfde plek hadden. Het
     hogere pack heeft gewonnen. Controleer of dat de bedoeling is.
   - `missing:` betekent dat een model, texture of geluid verwijst naar een bestand dat niet bestaat.
     Zulke fouten zaten meestal al in het originele pack.
   - Onderaan staat de **SHA-1**. Die heb je nodig voor `server.properties`.
5. **Gebruik het pack.**
   - Als los texturepack: zet de zip in de map `resourcepacks`.
   - Als server-pack: upload de zip naar een plek met een directe downloadlink en zet in
     `server.properties`:

     ```properties
     resource-pack=https://.../TheKingdomServer-alles.zip
     resource-pack-sha1=<sha1 uit de uitvoer>
     require-resource-pack=true
     ```

## Wat er precies samengevoegd wordt

De meeste bestanden worden gewoon overschreven door het hogere pack. Een paar bestanden voegt
Minecraft zelf samen, en dat doet dit script ook:

| Bestand | Hoe |
|---|---|
| `assets/<ns>/sounds.json` | Per geluid worden de lijsten samengevoegd. Met `"replace": true` vervangt het hogere pack de lijst. |
| `assets/<ns>/atlases/*.json` | Alle `sources` achter elkaar, het laagste pack eerst. |
| `assets/<ns>/lang/*.json` | Alle teksten samen. Bij dezelfde sleutel wint het hogere pack. |
| `assets/<ns>/font/*.json` | Alle `providers` achter elkaar, het laagste pack eerst. |
| `pack.mcmeta` | Wordt opnieuw gemaakt met het hoogste `pack_format`. Overlays van alle packs blijven behouden. |
| `pack.png` | Komt uit het hoogste pack dat er een heeft. |

## Waar je op moet letten

- **`pack_format`:** gebruiken de packs verschillende waarden, dan krijg je een waarschuwing. Voor
  Minecraft 1.21.4 is het 46.
- **`custom_model_data` in `assets/minecraft/items/*.json`:** gebruiken twee packs hetzelfde item
  (bijvoorbeeld allebei `diamond_sword.json`), dan wint het hogere pack helemaal. De modellen uit
  het lagere pack zie je dan niet meer. Het script meldt dit als `conflict:`. Je moet die twee
  bestanden dan zelf samenvoegen.
- **Grootte:** let op de groottelimiet van server-packs. Laat bronbestanden weg met `--drop`.
- **Geluiden:** Minecraft speelt alleen `.ogg` af. Een `.mp3` in een pack doet niets. Omzetten kan
  met bijvoorbeeld `ffmpeg -i lied.mp3 -c:a libvorbis lied.ogg`.
