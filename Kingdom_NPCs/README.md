# KingdomNPCs

A Paper plugin for cinematic NPCs. You record yourself, and an NPC that looks like a real player
replays the recording: the movement, the animations, and the real world interactions (blocks,
doors, chests, items, combat). Recordings can be edited, combined into multi-NPC scenes, and driven
by small scripts (sequences).

One jar runs on both supported server versions:

| Minecraft | Paper build tested | Java | Notes |
|-----------|--------------------|------|-------|
| 1.21.4    | 232                | 21+  | full support |
| 26.2      | 135                | 25+  | full support |

On any other version the plugin logs that the version is unsupported and disables itself. NPCs are
sent as packets, so a version needs its own adapter; the plugin does not guess.

## Installation

1. Download `KingdomNPCs-<version>.jar`: **Actions** tab → latest successful **Build** run →
   artifact **KingdomNPCs**.
2. Put it in `plugins/` and start the server.
3. Optional: edit `plugins/KingdomNPCs/config.yml`, `sequences.yml` and `animations.yml`, then run
   `/knpc reload`.

No other plugins are needed. If [KDisguises](../README.md) is installed, its skin library can be used
for NPC skins (`kdis:<id>`).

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
- Skins: `steve`, `alex`, `kdis:<id>` (KDisguises library), `player:<name>` (an online player's skin,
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
speed and world mode. `scene pause|resume|stop`, `scene loop <scene> on|off`, `scene info`,
`scene removetrack`. Scenes are stored in `scenes.yml`.

If two players recorded at the same time, attacks and item hand-overs between them are replayed
between the NPCs (an attack on the other recorder hits the NPC that plays that recording).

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
- Recordings store block states as strings. A recording made on one version that uses a block that
  does not exist on another version reports a `conflict` for that action there.

## Building

Needs JDK 21 and JDK 25 (the 26.2 adapter is compiled for Java 25; everything else for Java 21).

```
cd Kingdom_NPCs
./gradlew build
```

The jar is `Kingdom_NPCs/build/libs/KingdomNPCs-<version>.jar`. If Gradle cannot find both JDKs,
point it at them: `-Porg.gradle.java.installations.paths=/path/to/jdk21,/path/to/jdk25`.

Modules: `core` (everything that uses the Paper API, compiled against 1.21.4 and also checked
against 26.2 by `compileAgainstPaper262`), `nms/v1_21_4` and `nms/v26_2` (the packet adapters,
written against each version's own server code, which differ: entity ids, entity type constants,
player/avatar accessors, the profile class), `plugin` (the jar).

### Tests

- `./gradlew build` runs the unit tests: file format round trip and corruption, journal recovery
  (including a torn last write), interpolation, every editor operation and undo/redo, the sequence
  language, conditions, durations, default skin selection.
- `tools/e2e/` holds the end-to-end tests that were run against real Paper 1.21.4 and 26.2 servers
  with mineflayer bots (26.2 through ViaVersion and ViaBackwards): NPC creation and equipment,
  recording and real playback of walking, block place, block break and a door, conflict reports,
  visual mode, the editor, previews, scenes, sequences, click actions, pathfinding, chests and item
  drops, and persistence across a restart. They expect a server started with its console read from
  `<server>/cmd.txt` and its output in `<server>/out.log`:
  `node npc_e2e.js <server-dir> <port> 1.21.4`, then after a restart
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
