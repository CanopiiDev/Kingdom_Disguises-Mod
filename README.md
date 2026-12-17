# KDisguises

> This repository also contains **KingdomNPCs**, a separate plugin for cinematic, recorded NPCs.
> See [`Kingdom_NPCs/README.md`](Kingdom_NPCs/README.md).
>
> **KingdomItems** (custom items from the resource pack, MythicMobs bosses from a menu, and war horns
> heard across the whole server) lives in [`Kingdom_Items/`](Kingdom_Items/README.md), and a tool to merge
> several server resource packs into one is in [`tools/pack-merger/`](tools/pack-merger/README.md).

A Paper plugin for player disguises: change a player's skin, username, display name, nametag and
tab-list name **without relogging**, with reusable presets and a skin library organised into groups.

One jar runs on both supported server versions:

| Minecraft | Paper build tested | Java | Notes |
|-----------|--------------------|------|-------|
| 1.21.4    | 232                | 21+  | full support |
| 26.2      | 135                | 25+  | full support (Mojang's year-based versioning; 26.2.x hotfixes use the same adapter) |

On any other version the plugin starts in **API-only mode**: display names, tab-list names and
nametags still work, but usernames and skins (which need packet access) cannot be changed. The
console says so on startup.

## Installation

1. Download `KDisguises-<version>.jar`:
   - from the **Actions** tab → latest successful **Build** run → artifact **KDisguises**, or
   - from **Releases** (a release is published automatically for every `v*` tag).
2. Put the jar in your server's `plugins/` folder and start the server.
3. Edit `plugins/KDisguises/config.yml` and `messages.yml` if you want, then run `/kdis reload`.

No other plugins are required. KDisguises works on online-mode and offline-mode servers and behind
ViaVersion/ViaBackwards.

## Commands

The root command is `/kdis` (aliases `/kdisguise`, `/kdisguises`). Every command has tab completion.
`<player>` is an online player's real name; most commands also work from the console.

| Command | Description |
|---------|-------------|
| `/kdis disguise <player> <preset>` | Apply a preset to a player |
| `/kdis undisguise [player]` | Remove a disguise (yourself if no player is given) |
| `/kdis skin <player> <source> [classic\|slim]` | Change a player's skin |
| `/kdis name <player> <name>` | Change the visible username (`--reset` to clear) |
| `/kdis nametag <player> <text>` | Change the nametag above the head (`--reset` to clear) |
| `/kdis tabname <player> <text>` | Change the tab-list name (`--reset` to clear) |
| `/kdis displayname <player> <text>` | Change the chat display name (`--reset` to clear) |
| `/kdis list` | List disguised players with their real names |
| `/kdis preset list` | List the presets you can use (click to apply) |
| `/kdis preset create <name>` | Create a preset from your current disguise (or an empty one) |
| `/kdis preset apply <name>` | Apply a preset to yourself |
| `/kdis preset info <name>` | Show a preset |
| `/kdis preset edit <name> <field> <value>` | Edit a preset: `skin`, `clearskin`, `username`, `displayname`, `nametag`, `tabname`, `shared`, `meta <key> [value]`, `rename` |
| `/kdis preset delete <name>` | Delete a preset |
| `/kdis skins` | Open the skin library GUI |
| `/kdis skin add <name> <source> [classic\|slim]` | Save a skin to the library |
| `/kdis skin remove <name>` | Remove a skin from the library (and from every group) |
| `/kdis skin info <name>` / `/kdis skin list` | Inspect the library |
| `/kdis skin group create <group>` | Create a group |
| `/kdis skin group rename <group> <new name>` | Rename a group |
| `/kdis skin group delete <group>` | Delete a group (its skins stay in the library) |
| `/kdis skin group add <skin> <group>` | Add a skin to a group |
| `/kdis skin group remove <skin> <group>` | Remove a skin from a group |
| `/kdis skin group move <skin> <from> <to>` | Move a skin between groups |
| `/kdis skin group list` | List groups |
| `/kdis reload` | Reload `config.yml` and `messages.yml` |
| `/kdis version` / `/kdis help` | Version and command overview |

### Skin sources

| Source | Example | Notes |
|--------|---------|-------|
| Minecraft account | `Notch` or `player:Notch` | Looked up through Mojang; online players' current skins are used directly |
| Image URL | `https://example.com/skin.png` or `url:...` | Needs `kdisguise.skin.upload` |
| Uploaded PNG | `myskin.png` or `file:myskin.png` | Put the file in `plugins/KDisguises/uploads/`; needs `kdisguise.skin.upload` |
| Saved skin | `saved:knight` | A skin from the library |

Add `classic` (Steve, also `steve`/`wide`) or `slim` (Alex, also `alex`) to choose the arm model;
otherwise it is detected from the image (configurable).

Images are checked before they are used: they must be real PNG files no larger than
`skins.max-upload-size-kb`, 64×64 (or legacy 64×32, converted automatically), and URLs must be
http(s) and may not point at loopback, private or link-local addresses (also checked after every
redirect). Minecraft clients only display skins that Mojang hosts and signs, so URL and uploaded
images are signed through [MineSkin](https://mineskin.org). This works without an account, but the
anonymous rate limit is low — set `skins.mineskin.api-key` for busy servers. Signed results are
cached by image hash, so the same image is only signed once.

### Text formats

Nametags, tab names and display names use [MiniMessage](https://docs.advntr.dev/minimessage/format.html),
restricted to colours, decorations, gradients, rainbow and reset (no click, hover, insertion or
other tags). `<name>` is replaced with the visible name, for example:

```
/kdis tabname Alice <gold>[VIP] <name>
/kdis nametag Alice <red>[Guard] <aqua><name>
```

For nametags the text before `<name>` becomes the team prefix, the text after it the suffix, and the
colour that is active at `<name>` colours the name (Minecraft always draws the profile name itself).

## Skin library GUI

`/kdis skins` opens a chest menu with **All skins**, **Ungrouped skins** and one entry per group.
From there you can browse skins page by page, apply a skin to yourself (or remove your disguise), add
or remove skins from a group, move a skin to another group, create a preset from a skin, delete skins,
and create, rename or delete groups (names are typed in chat; type `cancel` to abort). Groups only store references to library skins — a skin is stored once
no matter how many groups contain it, and deleting it removes it from every group.

## Permissions

All permissions default to op. Give ordinary players `kdisguise.player` for self-service disguises.

| Permission | Grants |
|------------|--------|
| `kdisguise.use` | Use `/kdis`, list presets, open the skin library |
| `kdisguise.disguise.self` | Disguise yourself (presets, name, display name, nametag, tab name) |
| `kdisguise.disguise.others` | Apply or remove disguises on other players |
| `kdisguise.undisguise` | Remove your own disguise |
| `kdisguise.skin` | Change skins from player names and saved skins; add skins to the library |
| `kdisguise.skin.upload` | Use `url:` and `file:` sources |
| `kdisguise.preset.create` / `.edit` / `.delete` | Manage your own presets |
| `kdisguise.groups` | Create, rename and delete groups and organise your skins |
| `kdisguise.reload` | `/kdis reload` |
| `kdisguise.seereal` | See real names in `/kdis list` and tab completion |
| `kdisguise.bypass.cooldown` | Skip the skin change cooldown |
| `kdisguise.bypass.limits` | Skip per-player preset and skin limits |
| `kdisguise.player` | Bundle: use, disguise.self, undisguise, skin, preset.create/edit/delete |
| `kdisguise.admin` | Everything, including other players' presets, skins and groups |

Presets, skins and groups belong to the player who created them. Other players can only change or
delete them with `kdisguise.admin`. A preset marked `shared` (`/kdis preset edit <name> shared true`)
can be used — but not edited — by everyone.

## Configuration

`plugins/KDisguises/config.yml` is commented; the main sections are:

- `version-adapter` – `auto`, `1.21.4`, `26.2` or `api-only`.
- `storage` – data folder, save delay, `.bak` backups (used automatically if a file is corrupt).
- `cache` – size and lifetime of Mojang lookups and MineSkin results, optionally saved to disk.
- `network` – timeouts, worker threads, user agent, private-address blocking, redirects.
- `skins` – default model, max PNG size, uploads folder, legacy skins, cooldown, Mojang/MineSkin endpoints.
- `disguise` – show the disguise to the player themselves, keep disguises across relogs and restarts,
  skin used for name-only disguises (`keep`, `clear`, `lookup`), message scrubbing, tab-complete hiding.
- `formatting` – default display-name, tab-list and nametag formats and the maximum length.
- `nametag` – enable team-based nametags, collision, resync interval.
- `limits` – presets and skins per player, total groups.
- `debug` – extra logging.

All player-facing text is in `messages.yml`.

Data is stored as JSON in `plugins/KDisguises/data/` (`skins.json`, `groups.json`, `presets.json`,
`disguises.json`, `cache.json`). Files are written atomically off the main thread.

## How it works

- Usernames and skins are changed **only in the packets sent to clients**: a Netty handler rewrites
  the game profile in player-info packets. The player's real UUID, `getName()`, permissions,
  inventory, statistics, ops/whitelist/ban entries and saved player data are never touched.
- Other players see the change immediately (the player is hidden and re-shown to them). The
  disguised player sees their own new skin and name after a same-world respawn, the same mechanism
  Paper uses for its own profile changes (disable with `disguise.show-to-self: false`).
- Nametags use scoreboard teams on the main scoreboard and on every player's scoreboard; tab-list
  names and display names use the Paper API.
- Disguises are applied before the join packets are sent, so a reconnecting disguised player is
  never shown under their real name.

## Limitations

- **The real UUID is still sent to clients.** It is needed for entity tracking and signed chat. A
  modified client can look the UUID up and find the real account; KDisguises hides identities from
  normal players, not from determined ones.
- **Server-side name lookups use real names.** Commands such as `/msg`, `/tp` or `/ban` take the real
  name; vanilla `/list` and the console show real names.
- **Other plugins** that put `player.getName()` into chat formats, scoreboards or holograms will show
  the real name. Plugins that use the display name show the disguise.
- **Join, quit, kick, death and advancement messages** are rewritten to the disguise name
  (`scrub-real-names-in-messages`). Messages sent by other plugins are not rewritten.
- **Teams:** a disguised player with a custom nametag is moved into a KDisguises team for the disguise
  name. Teams that other plugins assigned to the real name (colours, prefixes, collision, friendly
  fire) do not apply to the disguise name while the disguise is active. `nametag.collision` controls
  collision for those teams.
- **Self refresh:** showing the disguise to the player themselves uses a same-world respawn, so the
  screen briefly reloads; a player riding an entity may appear dismounted on their own screen until
  they remount.
- **Skin lookups** depend on Mojang's and MineSkin's APIs and their rate limits. Failures are reported
  in chat and nothing is changed. Without access to those services only saved skins work.
- **Name validation:** disguise names must be valid Minecraft names (3–16 letters, digits or `_`), and
  by default may not belong to another online player or another disguise.
- URL checks resolve the host before downloading; a DNS server that answers differently between the
  check and the download (DNS rebinding) is not fully prevented.

## Building

Requirements: JDK 21 and JDK 25 (Gradle toolchains can download them automatically).

```bash
./gradlew build
```

The plugin jar is written to `build/libs/KDisguises-<version>.jar`. `build` also runs the unit tests
and compiles the shared code against the Paper 26.2 API.

Project layout:

| Module | Contents |
|--------|----------|
| `common` | Plugin code against the Paper API: services, storage, commands, GUI, tests |
| `nms/v1_21_4` | Packet adapter for Minecraft 1.21.4 (Java 21) |
| `nms/v26_2` | Packet adapter for Minecraft 26.2 (Java 25) |
| `plugin` | Resources and the shaded jar containing all of the above |

The adapter for the running server is loaded by reflection, so the 26.2 adapter's Java 25 classes are
never loaded on a Java 21 server.

### GitHub Actions

`.github/workflows/build.yml` builds and tests every push and pull request and uploads the jar as the
**KDisguises** artifact. Pushing a tag such as `v1.0.0` also attaches the jar to a GitHub release.
