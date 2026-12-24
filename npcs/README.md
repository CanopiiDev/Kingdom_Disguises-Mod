# NPCs (formerly KingdomNPCs)

> This is the **NPC module** of [Kingdom Opname Utilities](../README.md). It used to be the
> standalone KingdomNPCs plugin; it now ships inside `KingdomOpnameUtilities-<version>.jar`. Its files
> live in `plugins/KingdomOpnameUtilities/npcs/`.

Cinematic NPCs. You record yourself, and an NPC that looks like a real player
replays the recording: the movement, the animations, and the real world interactions (blocks,
doors, chests, items, combat). Recordings can be edited, combined into multi-NPC scenes, and driven
by small scripts (sequences).

One jar runs on both supported server versions:

| Minecraft | Paper build tested | Java | Notes |
|-----------|--------------------|------|-------|
| 1.21.4    | 232                | 21+  | full support |
| 26.2      | 135                | 25+  | full support |

On any other version the module logs that the version is unsupported and switches itself off (the other modules keep working). NPCs are
sent as packets, so a version needs its own adapter; the plugin does not guess.

## Installation

1. Install `KingdomOpnameUtilities-<version>.jar` (see the [main README](../README.md)).
2. Optional: edit `plugins/KingdomOpnameUtilities/npcs/config.yml`, `sequences.yml` and
   `animations.yml`, then run `/knpc reload`.

The skin library of the [disguises module](../disguises/README.md) can be used for NPC skins
(`kdis:<id>`).

## Quick start

```
/knpc create guard alex            NPC at your position, Alex skin
/knpc equip guard hand iron_sword  or: /knpc equip guard all  (copies your armour and hands)
/knpc rec start patrol             record yourself; walk around, open a door, place a block...
/knpc rec stop                     saved as "patrol"
/knpc play guard patrol            the NPC repeats it, including the door and the block
/knpc report guard                 what happened during the playback
```

## NPCs

- Real player model with a hidden nametag by default. NPCs are not in the tab list and are not
  ArmorStands or other entity types.
- Skins: `steve`, `alex`, `random` and `default:<0-17>` (the default player skins), `kdis:<id>` (skin library of the disguises module), `player:<name>` (an online player's skin,
  otherwise Mojang's), `mojang:<name>`, `recording:<name>` (the skin of whoever made a recording).
- Equipment in all six slots, poses (standing, crouching, sleeping, swimming, sitting), left-handed
  NPCs, look-at-nearest-player, click actions.
- Stored in `npcs.json` and restored after a restart. Only players within `npc.view-distance`
  receive the NPC's packets; NPCs in unloaded chunks are not sent.

## Recording

`/knpc rec start <name> [interval] [notes...]` records the player who runs it. The interval is the
number of ticks between motion samples (default 1 = every tick).

Captured every sample: position, yaw, head pitch, body yaw, on-ground, sneaking, sprinting,
swimming, gliding, on fire, invisible, riding, pose, and the hand in use (eating, drinking, drawing a
bow or crossbow, raising a shield).

Captured as timed actions:

| Action | Source |
|--------|--------|
| arm swings | `PlayerArmSwingEvent` |
| equipment changes (all slots) | compared every sample |
| block place / break, break progress | block events |
| doors, trapdoors, gates, levers, buttons, pressure plates, redstone results | the block states around an interaction are watched for a few ticks (`recording.watch-*`) and every change is recorded |
| chest / container open, slot changes, close | inventory events |
| item drop and pickup | drop and pickup events (the dropped item's id is kept, so in a scene another NPC can pick it up) |
| eating and drinking | consume event |
| arrows, tridents, snowballs, potions, ... | projectile launch (type, item, velocity, critical) |
| attacks, damage taken, death | damage events |
| bed enter / leave | bed events |

Teleports, world changes and respawns are stored as a *cut* so playback jumps instead of sliding.
Several players can record at the same time.

Controls: `rec pause`, `rec resume`, `rec cancel`, `rec stop`, `rec list`, `rec info`,
`rec rename`, `rec duplicate`, `rec delete`, `rec preview <name> [speed]` (a temporary NPC only you
can see, with world changes shown only to you), `rec stoppreview`.

### Storage and crash safety

- Recordings are a compact binary format (`.knr`: delta-encoded, deflate-compressed, CRC-checked).
  Steady walking at full precision takes under 6 bytes per frame (checked by a unit test); the
  5-second test recording with 10 actions is about 600 bytes.
- All file I/O runs on a separate thread; nothing reads or writes files on the main thread.
- While recording, a journal is written every `recording.journal-interval` ticks. After a crash
  or a power cut the recording is recovered up to the last journal write on the next start (tested
  by killing the server with `kill -9` while recording).

## Playback

`/knpc play <npc> <recording> [options]`

| Option | Meaning |
|--------|---------|
| `speed <x>` | 0.05 to 16 |
| `from <t>` / `to <t>` | play only part of it |
| `world real\|visual\|none` | `real` (default) changes the world for everyone; `visual` shows block changes, sounds and chests only to viewers (no real changes); `none` plays motion only |
| `loop` | start again at the end |
| `return` | go back to the NPC's home position afterwards |
| `drops` | broken blocks drop items (off by default) |
| `offset <dx> <dy> <dz>` / `here` | play somewhere else (`here` = whole-block offset to your position) |

Positions are interpolated between samples at the playback speed, without losing timing: actions
fire on their recorded tick. Interpolation never crosses a cut or a world change.

Every real world action is checked before it is applied. If the world no longer matches (the block
is already gone, a different block is in the way, the chest no longer holds the recorded item), the
action is skipped and reported instead of being forced or faked. `/knpc report <npc>` lists each
outcome: `real`, `visual only`, `npc` (animation of the NPC itself), `missing target`, `conflict`,
`deferred` (the chunk was not loaded; the change is applied when it loads, and survives a restart),
`skipped`.

Items dropped by NPCs cannot be picked up by players, mobs or hoppers. Playback of NPCs is never
recorded as a player's actions.

`/knpc pause|resume|stop <npc>`, `/knpc stop all`.

## Editor

`/knpc edit open <recording>` opens a working copy; nothing is written until `/knpc edit save`.

| Command | Effect |
|---------|--------|
| `trim <from> <to>` | keep only that range |
| `cut <from> <to>` | remove a section (the NPC jumps; equipment changes inside are kept as their net result) |
| `pause <at> <length>` | hold the pose |
| `speed <factor> [from to]` | change the speed of all or part |
| `shift <from> <to> <delta> [type]` | move action timing, optionally only one action type |
| `split <at> <second-name>` | the second half is saved as a new recording |
| `merge <other> [gap]` | append another recording |
| `replace <from> <to> <other>` | replace a section with another recording |
| `undo` / `redo` | 30 steps |
| `preview [speed] [from]` | preview the edited version (only you see it) |
| `save [name]`, `info`, `close` | |

Times accept ticks (`40`) or units (`2s`, `1.5s`, `1m`, `500ms`).

## Scenes (several NPCs in sync)

```
/knpc scene create battle
/knpc scene add battle knight charge
/knpc scene add battle archer volley offset 2s speed 1.2
/knpc scene play battle
```

All recordings are loaded first, then every track starts in the same tick with its own offset,
speed and world mode. `scene pause|resume`, `scene loop <scene> on|off`, `scene info`,
`scene removetrack`, `scene copy <scene> <new>`, `scene list` (shows which scenes are playing).
Scenes are stored in `scenes.yml`.

If two players recorded at the same time, attacks and item hand-overs between them are replayed
between the NPCs (an attack on the other recorder hits the NPC that plays that recording).

### Stopping, rollback and hidden NPCs

`/knpc scene stop <scene|all>` stops a scene and by default:

1. **rolls the world back**: every block the scene changed (NPC block actions, TNT, explosions, fire,
   chests, falling blocks, flowing water and lava it caused) gets its old state back, and the items
   and entities the scene spawned are removed;
2. **hides its NPCs**, so the area is empty and ready for the next scene. Hidden NPCs keep their
   data; `/knpc show scene:<scene>` (or `/knpc show <npc>`, `/knpc show all`) brings them back, and
   playing a scene or `/knpc play` shows them again automatically.

Options: `scene stop <scene> keep` keeps the world changes, `scene stop <scene> show` leaves the NPCs
visible. Per scene: `scene rollback <scene> on|off|default` and `scene hide <scene> on|off|default`;
the defaults are `scenes.rollback` and `scenes.hide-npcs-on-stop` in `config.yml`. Also
`/knpc hide <npc|scene:<name>|all>`.

When a scene ends by itself (not looping), the NPCs stay where they are and the changes stay until
you stop it, so you can film the aftermath. `/knpc stop all` and a server shutdown also roll back
running scenes (a shutdown does not hide the NPCs).

### Switching scenes

`/knpc scene switch <next> [current]` stops the current scene (or every playing scene), rolls it back
and hides its NPCs, then plays `<next>` in the same command. Aliases: `swap`, `next`.

### Effects: TNT, explosions, fire, lightning

Effects are added at your own position:

```
/knpc scene effect add battle tnt at 3s fuse 2s power 4      primed TNT that falls and explodes
/knpc scene effect add battle explosion at 5s power 3 fire   an explosion right there (fire: sets fires)
/knpc scene effect add battle fire at 1s                     lights a fire
/knpc scene effect add battle lightning at 6s                lightning (visual, no damage or fire)
/knpc scene effect list|clear battle    /knpc scene effect remove battle 2
```

`at` is the time from the start of the scene. Power goes up to 20, the fuse up to 60 s. TNT that
players light while recording (with flint and steel, fire charges or burning arrows) is recorded
too and is lit again by the NPC on playback. A scene can also hold only effects and no NPCs.

Everything an effect destroys is rolled back on stop, including chain reactions (other TNT, blocks
that burn). Explosions do not drop items unless `scenes.explosion-drops` is on.

### Crowds

A crowd is many NPCs that play the same recording(s) in a grid, each with a slightly different
start time and speed so they do not move as one block:

```
/knpc rec start march                         record one soldier marching
/knpc rec stop
/knpc scene crowd add battle march 200 spacing 1.5
/knpc scene play battle
```

Options: `name <crowd>`, `spacing <blocks>` (1.5), `rows <n>` (default: square), `scatter <0..1>`
(0.35, random shift inside the grid), `jitter <time>` (20 ticks, random start delay), `vary <0..0.5>`
(0.05, speed difference), `skin random|steve,alex,kdis:knight,...`, `world real|visual|none`
(default `none`: crowds do not change the world) and `here` (the crowd stands around you instead of
around the place where the recording started). Several recordings, comma separated
(`march,march2,march3`), are spread over the members. Up to 500 NPCs per crowd.

The members are normal NPCs named `<crowd>_1`, `<crowd>_2`, ... `scene crowd list <scene>` shows
the crowds, `scene crowd remove <scene> <crowd>` deletes the crowd and its NPCs. `/knpc list` and
`scene info` show a crowd as one line. Each recording is read from disk once, whatever the crowd's
size.

### WorldGuard

- **Recording in protected regions.** WorldGuard cancels block place and break for players without
  build rights, so before this version nothing was recorded there. Now the action is still recorded
  (the player gets one message that the world does not change now) and the NPC does it on playback.
  Turn this off with `recording.record-blocked-actions: false`.
- **Playback** changes blocks directly, so WorldGuard does not stop NPCs.
- **Scene explosions** go through regions with `tnt deny` or `other-explosion deny`: the scene's own
  TNT and explosions break blocks, and the scene puts them back when it stops. Turn this off with
  `scenes.bypass-protection: false`. Explosions that players cause are never let through.

Tested with WorldGuard 7.0.13 (Paper 1.21.4) and 7.0.19 (26.2).

### Config (`config.yml`)

```yaml
recording:
  record-blocked-actions: true   # record block actions that WorldGuard blocked
scenes:
  rollback: true                 # roll back a scene's world changes when it stops
  hide-npcs-on-stop: true        # hide a scene's NPCs when it stops
  area-margin: 12                # blocks around the scene's NPCs and effects that count as "the scene's area"
  explosion-drops: false         # explosions from scenes drop items
  bypass-protection: true        # scene explosions go through WorldGuard
```

Changes that happen inside the scene's area while it plays (around its NPCs and effects, plus
`area-margin`) are rolled back: fire spreading, leaves decaying, water flowing, falling sand. Changes
that players make by hand are not part of the scene and are kept.

## Sequences

Small scripts in `sequences.yml` (examples and the full command list are in that file):

```yaml
sequences:
  guard_patrol: |
    repeat forever {
      move ~6 ~ ~0 walk
      animate lookaround
      move ~-6 ~ ~0 walk
      if chance 20 { say "All quiet." }
    }
```

Commands: `play`, `wait`, `animate`, `move` (A* pathfinding: steps, drops, ladders and vines,
no corner cutting, avoids lava, fire, cobwebs, powder snow, berry bushes), `look`, `face`, `tp`,
`equip`, `pose`, `swing`, `say`, `command`, `set`/`unset` flags, `await <npc>`, `scene`, `sequence`,
`reset`, `stop`. Control flow: `repeat <n|forever>`, `if / else if / else` with `flag`, `near`,
`chance`, `day`, `night`, `busy`, `idle`, `player`, `not`, `and`, `or`, and `npc <name> { }` to run a
block on another NPC in parallel.

`/knpc seq run <npc> <sequence>`, `/knpc seq exec <npc> <script>` (statements separated by `;`),
`/knpc seq stop <npc>`, `/knpc seq status`, `/knpc click <npc> <sequence|script|none>` (runs on
right-click), `/knpc flag set|unset|list`. Scripts are checked when loaded; mistakes are reported
with their line number.

Built-in animations (`/knpc anim <npc> <name> [time]` or `animate` in a sequence): `wave`,
`point`, `punch`, `sword`, `bow`, `crossbow`, `eat`, `drink`, `block`, `nod`, `shake`,
`lookaround`, `jump`, `sneak`, `sit`, `lie`, `hurt`. Custom ones go in `animations.yml`.

Other plugins can listen to `dev.canopii.kingdomnpcs.api.NpcClickEvent` (cancellable).

## Permissions

| Permission | Allows |
|------------|--------|
| `kingdomnpcs.admin` | everything, including `/knpc reload` |
| `kingdomnpcs.npc` | create, remove and configure NPCs |
| `kingdomnpcs.record` | record yourself, previews |
| `kingdomnpcs.recordings` | delete, rename, duplicate recordings |
| `kingdomnpcs.play` | playback, move, animate, reset |
| `kingdomnpcs.edit` | the editor |
| `kingdomnpcs.scene` | scenes |
| `kingdomnpcs.sequence` | sequences, click actions, flags |

All default to op. The command is `/knpc` (aliases `/kingdomnpcs`, `/npc`).

## Limitations (honest list)

- **Sounds are not captured.** Playback plays the sounds that belong to an action (block place and
  break, door, trapdoor, gate, lever, button, chest, eating, throwing, hurt). Other sounds a player
  made while recording are not stored. The format has a `Sound` action type, but nothing records it
  yet.
- **Markers** exist in the format and in playback, but there is no command to add them yet.
- **Wave and point** are approximations made from arm swings and head movement; Minecraft has no
  real waving or pointing pose for players.
- **Death** plays the death sound; the NPC does not fall over the way a dying player
  does, because NPCs have no health.
- **Beds**: the NPC lies in the bed, but the bed block is not marked as occupied.
- **Visual mode** shows block changes, sounds and chests only to viewers, but does not spawn
  projectiles or dropped items.
- **Sitting** uses an invisible seat entity. The seat height is configurable
  (`npc.seat-attachment`, `npc.sit-height-offset`) because it has not been checked by eye on every
  client version.
- **Pathfinding** treats carpets and snow layers as full blocks in some cases, and does not open
  doors.
- **Flags** used by sequences are kept in memory only and reset when the server restarts.
- **Scene rollback** is kept in memory. If the server crashes while a scene plays, its changes stay.
  Paintings and item frames destroyed by a scene explosion are not put back, and changes in chunks
  that unload while the scene plays may be missed.
- Recordings store block states as strings. A recording made on one version that uses a block that
  does not exist on another version reports a `conflict` for that action there.

## Building

The module is built as part of the whole plugin; see the main README. Projects: `:npcs:core`
(everything that uses the Paper API, compiled against 1.21.4 and also checked against 26.2 by
`compileAgainstPaper262`), `:npcs:nms:v1_21_4` and `:npcs:nms:v26_2` (the packet adapters, written
against each version's own server code, which differ: entity ids, entity type constants,
player/avatar accessors, the profile class).

### Tests

- `./gradlew build` runs the unit tests: file format round trip and corruption, journal recovery
  (including a torn last write), interpolation, every editor operation and undo/redo, the sequence
  language, conditions, durations, default skin selection.
- [`tools/e2e/`](../tools/e2e/) holds the end-to-end tests that were run against real Paper 1.21.4 and 26.2 servers
  with mineflayer bots (26.2 through ViaVersion and ViaBackwards): NPC creation and equipment,
  recording and real playback of walking, block place, block break and a door, conflict reports,
  visual mode, the editor, previews, scenes with TNT, explosions, fire and rollback, crowds, WorldGuard, sequences, click actions, pathfinding, chests and item
  drops, and persistence across a restart. They expect a server started with its console read from
  `<server>/cmd.txt` and its output in `<server>/out.log`:
  `node npc_e2e.js <server-dir> <port> 1.21.4`, `node scene_e2e.js <server-dir> <port> 1.21.4` (scene effects, rollback,
  switching, hidden NPCs, a crowd of 100, and WorldGuard when it is installed), then after a restart
  `node npc_e2e.js <server-dir> <port> 1.21.4 restart`, and `node items_e2e.js <server-dir> <port> 1.21.4`.

Not covered by an automated test yet: bows, crossbows, tridents, shields and eating during
playback, combat and item hand-overs between NPCs in a scene, beds, multi-world recordings, the `deferred` path for
unloaded chunks. These are implemented and compile on both versions, but have not been checked on a
running server.

## Roadmap

1. End-to-end tests for the uncovered actions above.
2. Capture of arbitrary sounds and a `rec marker <label>` command.
3. Door handling in the pathfinder.
4. Persistent sequence flags.
5. A death fall-over animation.
