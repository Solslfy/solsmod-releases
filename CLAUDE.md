# Solsmod (Solsmod-26.2-fabric)

The owner's (Lane, "Solslfy"/"Stone") Minecraft **26.2** Fabric mod. It runs on
their server **mc.solslfy.com** and on players' clients. It merges three mods the
owner may share: Event Detector, Wireless Redstone and Orbital Strike, plus a lot
of Solsmod's own features.

## Where things are

This repo, `Solslfy/solsmod-releases`, is **public**:
- `source` branch: this code. Work starts here and PRs go into `source`.
- `main` branch: only the released jars (`jars/`) and `latest.json`
  (`{"version","file","sha256"}`). The in-game auto-updater reads
  `https://raw.githubusercontent.com/Solslfy/solsmod-releases/main/latest.json`
  (`AutoUpdater.java`). Never put code on `main`.

Code layout (`splitEnvironmentSourceSets`: `src/main` runs on both sides, `src/client` only on clients):
- `dev/stone/solsmod/`: Solsmod itself. `SolsMod.java` (init, `/help` entries in `MORE_HELP`),
  `SolsCommands.java` (`/solsmod-setting`, its list `OS_SETTINGS` and `current()`), `SolsPolymer.java`
  (client fingerprint), `AutoUpdater.java`, `ServerRestart.java` (`/restart`, countdown, daily, update restarts),
  `FastHoppers.java`, `ItemPassMemory.java`, and packages: `sub/` (sub servers, lobby, ranks, homes, `/rtp`,
  `/tpa`, backups, disguise, vanish, world export/import, per-sub settings), `pearl/` (Pearl Drop, NPCs),
  `copycat/`, `sorter/` (sorter hopper), `autodropper/`, `sensor/`, `glass/`, `guardian/`, `pulse/`,
  `galaxy/` (galaxy sub servers: planets, ages, ships, guns, invasions, nuclear things, power armor, kits),
  `assistant/` (AI assistant NPC, `AssistantPlayer` + `FakeConnection` fake players),
  `agent/` (`/agent`: the owner talks to their code agent from the game, only the account Solslfy).
- `dev/stone/eventdetector/`: Event Detector. `com/stone/wirelessredstone/`: Wireless Redstone (`FrequencyData` knows every
  block in every world, also in chunks that aren't loaded; `WirelessView` is `/wireless`).
- `com/zack858/orbitalstrikewemmbu/`: Orbital Strike, and **`OrbitalStrikeConfig`**, which holds
  every server setting (`config/carpetfix.json`; field, `ConfigData` key, `load`, `save`,
  `loadDefaults`, getter/setter). `OrbitalStrikeCommands.applyOsSetting` changes them.
- Mixins: `src/main/resources/solsmod.mixins.json`, `solsmod.client.mixins.json`.
- `src/servertest/`: the server tests, `src/pictures/`: pictures in a real client (see Testing).

## Everything works for everyone (the owner's rule, for every change)

Before you call anything done, go through who can meet it, and test the ones it touches:

| Who | What they have | What has to work |
|---|---|---|
| No Solsmod, with the resource pack | vanilla blocks in our textures | it looks right, and everything can be used and set up |
| No Solsmod, said no to the pack | plain vanilla blocks and displays | you can tell what each block is, it has a name, and everything can be used and set up |
| Older Solsmod than the server | stand-ins like the two above, but its own screens and payloads | the same, nothing disconnects them, and they're told to update |
| Newer Solsmod than the server | the same | the same, and they're told the server is behind |
| Solsmod on a server without it | a vanilla server | nothing of ours is sent there or offered in creative |
| Same Solsmod | the real blocks | it still works like before |

- **Never only a screen of our own**: check `ServerPlayNetworking.canSend(player, X.TYPE)`, and give everyone else a chest menu
  (`ClickMenu`, text with `TextInputMenu`), or at the very least a command. A screen that can't open and says nothing is a bug.
  A key or client-only feature needs another way in too.
- **Payloads go to every version**: never change the format of one that was released, give the new one a new id. Send blocks and items by
  name (`Identifier`), never by number (`getId`): the numbers differ between versions. The same for enums that can grow.
- **Before the client sends anything**: `ClientPlayNetworking.canSend`. Before it uses one of our items or blocks with the server:
  `SolsModClient.serverSharesOurs()`. An item number the server doesn't know disconnects the player.
- **Which check**: `SolsPolymer.hasSolsmod...` = sees the real blocks, `seesStandIns` = doesn't, `canSend` = has that screen (an
  older Solsmod has it, and still sees stand-ins).
- **Text**: names of our blocks and items go through `SolsPolymer.named` (or the item's own name), or players without our language file
  read "block.solsmod.pearl_drop".
- **Tests**: a test player without the mod with and without the pack (`t.join(name)`, `t.join(name, false)`), see `StandInLookTest` for
  looks and `StandInUseTest` for using it. For another version, run the jar of an older release from `main` against your server, and your
  client against an older server.

## How it works (things that bite)

- **Polymer**: the server works for vanilla clients too. A client with Solsmod sends its version and a
  fingerprint (every Solsmod registry entry, block state and `SolsPolymer.PROTOCOL`). Same version or same
  fingerprint = it gets the real blocks, unless another mod moved their numbers on one side (`SolsPolymer.numbers`); otherwise vanilla stand-ins. Adding or changing a block, item or
  block state changes the fingerprint, so old clients see stand-ins until they update. Keep new client
  features working when the server doesn't have them (and the other way round): check
  `ServerPlayNetworking.canSend` before sending a payload.
- **Stand-ins and walking**: Polymer checks a vanilla player's movement against the stand-in's shape, not the real
  block's `getCollisionShape`. A stand-in must be about as thin as the block; what it can't be solid for (copycat panels
  on several sides) goes in `copycat/PanelWalls`, which puts players back who go through it.
  What a stand-in can't look like by its state alone (copycat stairs of a material with its own stairs) is sent as that
  block right after it, in `Shown.onPolymerBlockSend`. A display over a stand-in flickers and is gone from far away: only
  do that when there's no block for it, over the vanilla block closest in colour (`SolsPolymer.closest`), not an invisible
  one (Polymer's still hide the sides of the blocks next to them).
- **Copycat stairs and trapdoors with the resource pack** (`CopycatModels`): a block display only stretches the whole block, so
  its textures get squeezed. The pack has a model of every block in every shape instead, made from `copycat_textures.txt`: after a
  Minecraft update that adds blocks, run `tools/copycat-textures.py` again. What's under trapdoors and see-through stairs is invisible
  (`SolsPolymer.hides`), which can't be sent with `Shown.onPolymerBlockSend` (Polymer turns it into the vanilla block it borrowed): send
  nothing there and let Polymer do it. A stand-in for something you click must be clickable by hand too (never iron): if the player's
  game thinks nothing happened, it also uses the item they hold.
  Invisible stairs still hide the sides of the blocks around them, so glass stairs draw those again (`CopycatHolder.behind`).
- **Creative**: the server tells its own version, fingerprint and numbers too, so a Solsmod game knows whether its own items mean the same there
  (`SolsModClient.serverSharesOurs`). If not, it shows the server's stand-ins of them in creative instead (`CreativeStandInFilterMixin`).
- **Clicking a stand-in** with a block in hand: the player's game thinks it was placed and shows one less. `StandInClickMixin` sends their items again.
- **Without the resource pack** (`StandInLook`, `TexturesHint`): a player who once pressed No to the pack is never asked again
  by the game, it says no by itself. Only a pack that's `required` asks again, which `/solsmod-textures` does. They see a plain
  vanilla block with the picture drawn on its sides by displays, so a new block with its own texture gets a look in
  `StandInLook` too. Displays that depend on the pack go in a holder that implements `SolsPolymer.PackLook` (it's sent
  again when the pack loads), without a visibility predicate on them: that one also holds back taking them away.
- **Sub servers** are Fantasy runtime worlds `solsmod:sub_<name>[_nether|_end]`, each with its own player
  state and its own settings file (`world/solsmod/subservers/settings/<name>.json`). `getConfig()` returns
  the settings of the sub server in context: wrap code that runs outside a level tick or packet in
  `SubSettings.enter(level)` / `restore(before)`. The lobby is protected (no break/place/damage/hunger
  for non-builders). A `PlayerBlockBreakEvents.BEFORE` listener that changes blocks itself (copycat panels lose one side)
  must be registered after `SubServers.register()` and `GalaxyEvents.registerClicks()`, or it skips every protection.
- **Pearl Drop** (`pearl/PearlDrop`): the pearls come down like the wither cannon's shot, all in one tick from straight above, and open up
  from the middle. `pull` (the rod) and `redstone` (a new signal, remembered in the block entity: a block state would change the
  fingerprint) both end in `drop`. In a world with a roof the ground is `PearlDrop.spot` (the floor nearest to where it's aimed), never the heightmap.
- **Big crowds** (`pearl/NpcCrowd`, `pearl/BigDrop`): a drop of over 1,000 throws 600 pearls and lands everyone else a
  few at a time (saved in `world/solsmod/pearl_drops/` until it's done). Players near those see pearls too (`PearlRain`), which are
  only on their screens, never in the world. With over 500 NPCs loaded, the ones that only
  stand there rest: they're out of the world's tick list and entity tracker until something happens to them. Anything
  new that changes an NPC without `hurtServer`, a push, a move, new gear, an effect or synced data must call
  `NpcCrowd.Member.solsmod$happened()`, or it only shows about a minute later. Players are sent the nearest
  `npc-view-limit` NPCs. Test pearl drops with a big one too.
- **Chungie mode** (`NpcBrain.surround`, `hunt`): every NPC hunting a player has its own place in a ring around them, the front one
  in reach. Steering sets an NPC's speed anew each tick, so anything that nudges NPCs apart must come after it (`crowd(level, true)`).
  Its hits aren't scaled on Peaceful (`NpcPeacefulDamageMixin`): there the game turns every mob's hit on a player into nothing.
- **Names in commands** (`mixin/CommandNamesMixin`, `pearl/NpcCommands`): a name typed for a player or entity finds the real
  player first, then who's disguised as it (`Disguise.find`, where RCON and command blocks only get real names), then the Pearl Drop NPCs called that in the same sub server.
  `/give` and `/clear` have their own NPC version; other player-only commands say it's an NPC. In a new command, look
  players up with `Disguise.find`, show `Disguise.shownName` (suggest `Disguise.shownNames`, never `getOnlinePlayerNames`: ops disguise others who aren't ops), and refuse `Disguise.onlyDisguise` when it gives an account something.
- **Vanish** (`sub/Vanish`, the `Vanish*Mixin`s): nobody but themselves is ever sent anything about a vanished player.
  The tab list is filtered in one place (`VanishTabMixin`, every packet a player is sent), and tracking, sounds, chests, mobs, the
  locator bar, `/list` and the server list each have their own hook. Anything new that names, counts, finds or targets players
  for others must skip `Vanish.is(player)` (`Vanish.seen(list)`; in a command `Disguise.find`/`shownNames`, or `Vanish.hiddenFrom`).
- **Moderation** (`sub/Moderation`, `ModRecords`, `Freeze`, `InvSee`): /kick, /ban, /mute, /warn, /freeze, /invsee and the like. The
  game's own /kick, /ban and /pardon aren't registered (`ModerationReplaceMixin`), so these must keep taking what those took (selectors,
  RCON, functions). Who may use one is `Moderation.may` (an op's level, or a `Ranks.Perm` of whoever really typed it) and on whom is
  `refuse` (never upwards). A new staff command needs a `Ranks.Perm` with `staff`, both of those checks, `done` (history and staff
  messages) and an icon in `RankMenu.PermMenu`. What staff read goes through `nameFor`/`staffName`, or it gives a disguise or a vanished
  player away. A new way to talk belongs in `TALK`; a new delayed teleport must stop for `Freeze.is`.
- **Galaxies** (`galaxy/`, `/solsmod-sub create <name> galaxy`): one void world with a planet per player, each in
  the middle of its own 400 block square. Everything about one is in `solsmod_galaxy.dat` in that world's folder, so
  backups, restores and deleting include it. It adds **no blocks, items or entities** (vanilla players use all of it):
  gear is vanilla items with a hidden tag (`Gear.of`), vehicles and machines (`Rig`) are one saved item display plus
  looks, a hit box and seats that are made again whenever it loads. What they look like is `Models` (at most 55
  parts each, they're all entities; whoever sits inside looks out of a box, so keep heads inside one box and nothing in front of the pilot's eyes).
  The item (`models/item/galaxy/<id>.json`) is the same parts, made smaller: change both. Never take entities out of the world inside
  `ENTITY_LOAD`/`ENTITY_UNLOAD` (it crashes the server while a chunk unloads): schedule it. Anything shot from a rig must
  pass that rig to `Arms.shoot`, or it hits its own box. A planet's shape comes only from its seed and size (`PlanetShape`):
  changing that code changes the planets of galaxies that already exist, in the chunks nobody has seen yet.
  Saved with it are `Planet.land` (below) and `Planet.house`: planets from before 1.97.1 keep the plain starter house, new ones get the cottage.
  New planets since 1.100.0 (`Planet.land` = 1, saved) are a `LandShape`: 156 blocks wide, the type's own `Land` in the middle and mountains and four
  others around it, each with its own ground, `Growth`s (trees, boulders), plants, caves and biome (`Planet.biome`, never `type.biome`). They can't be
  wider: chunks further out may be saved as empty space. Every plant must be able to stay where it's put (a test looks at each one).
  `IslandShape` is every planet of 1.92.0 up to then, which stay as they are (a test compares them block by block). It's worked out for the biggest size, and a smaller planet shows less of it.
  Planets can't be made bigger (`/galaxy grow` was taken out in 1.93.1, so nobody
  gets endless land and ore), but the ones that were keep their size, so keep every size in `Planet.RADII`. `Galaxy.growMore`
  only finishes one that was still growing then: it adds blocks where the old size had none (`covers`) and never touches what
  people built. `BallShape` is the small planets of before 1.92.0, which stay as they are, or the middle of the bigger one. `/galaxy giveup` (`Galaxy.giveUp`, `resetMore`) makes the
  same planet like a new one (so one from before 1.100.0 gets the new lands), while its owner (`Civ.startOver`) waits on the station; `/galaxy stuck` only gets
  someone home. Players are shown `Civ.name()` (the disguise, also offline); `Civ.realName` is only for ops. A shield is seen as particles (`ShieldDome`). Who may be on a
  planet is `mayVisit` (visitors, `moderates`: ops and ranks with `galaxy_mod`); who may build and hurt there is `welcome`. A shield that's
  always on (`Galaxy.forever`: an op gave it to the player or their rank) is only taken down by an op: whatever ends or
  lowers `Civ.shield` must skip those. Whether a planet can be attacked is `shielded(planet)`, never `Civ.shield > 0`. The game mode has its own license,
  `LICENSE-GALAXY.md`, which is in every jar.
- **Space in a galaxy** (`SolarSystem`, the galaxy's `_end` world): `Galaxy.of(level)` is only the planets' world, `SolarSystem.of(level)` only space,
  `Galaxy.around(level)` either. `galaxy.players()` is everyone in both: for who's on a planet use `galaxy.on(player)` or `playersOn(planet)`, never a player's position alone. Where something is comes from the saved clock alone (`space.at(planet, clock)`: its `Orbit`, or `Collision` while two
  planets are leaving theirs), never store it. A planet's `orbit` number is its own: two planets may never share one. The sun and the balls are only on each player's
  screen (`SkyView`, looks in `BallLook`): what's further than they can see is drawn closer and smaller, riding on them.
  A ship goes from one world to the other with `Rig.travel` only, on a new entity (`Rig.root` changes). `Galaxy.trips` knows how often each went, so any copy from before a crash is thrown
  away; `Hangar` keeps ships nobody is in. Starting over takes their ships in space too (`Civ.lives`: one from an older life is thrown away when it loads there). Nothing may stay in space: whoever floats there is taken home after 15 seconds, except at an `Orbital` (someone's own station, real blocks at
  y 200, over every orbit). The Explorer Rocket (`SpaceProgram`) flies in stages kept in `Rig.more`, and gets shorter (`Rig.lift`, `Rig.height`); only who has been in space (`Civ.program`) can build ships.
  A `Collision` never touches ground that isn't `wild` (like the planet was made, far from houses, beds and rigs). Hurt someone before you move them to another world, not after: nothing hurts a player who's changing worlds.
- **Someone leaves**: use `PlayerLeaves.EVENT`, never `ServerPlayConnectionEvents.DISCONNECT`: Fabric calls that on the network's thread when the player's game closes the connection.
- **Galaxy's Nuclear Age** (`Nuclear`, `Missile`, `Reactor`, `Machines`, `Suit`, `Kit`): `galaxy.nuclear` holds and saves radiation, craters and missiles;
  whatever makes a planet new or takes it away calls `nuclear.forget`, and one that only gets another owner `nuclear.changedHands` (its craters are finished). A rig that's used up for good (launched, melted down) goes through `nuclear.spend`, or a
  crash brings it back. What a machine keeps is in `Rig.more` (saved, and packed up with it), and a rig's `age` runs twice as fast while a reactor runs
  (`Reactor.powers`): time real seconds with the game time. `RigType.WARHEAD` has the same gear as `MISSILE` and must stay after it. A power armor's
  `Gear` is only its icon in the workshop: the pieces come from `Suit.pieces` (`Gear.stacks`), with their own tag (`Gear.of` is null for them), power and modules
  on the chest piece, and boosts that are never saved (transient modifiers). A material with no cost (`Gear.built`) can't be built. A kit has
  nothing from a later age and no diamonds. A new item look goes in `SolsPolymer.LOOKS_SINCE`.
- **Aliens and empires** (`galaxy/Aliens`, `Empires`): `Planet.aliens` is whose land and `Village` a planet has, for good (it comes from the seed: changing
  `Village`, `People` or an alien `Land` changes planets that exist). `Planet.alien()` = they still have it themselves: `owner` is null then too, so "nobody's planet" is
  `owner == null && !alien()`. Their planets' ids begin at `Galaxy.ALIENS`, so which planet a new player gets never depends on them.
  Who lives there, guards, raiders and soldiers (`Fighter`) are never saved (`Rig.TEMP`): only who's dead (`Town.dead`), how many soldiers there are and how many rebels are
  left, and they're made again when a player is there. A new kind of fighter needs a side in `Fighter.fights`, `with` and `attacks` (turrets). Nothing they do drops anything.
  Before a planet gets another owner or is reset, call `Aliens.changedHands`. What the traders sell can never be made into what one of them buys (a test looks at every recipe):
  keep that when you add a `Deal`. Tribute is made for time played, never taken from anyone. `Empires.bound` says who can't attack whom. Who may hurt a guard or soldier is
  `Fighter.with` and `foe`: nothing hurts them that they wouldn't shoot back at. What others are told about someone's doing names them with `Galaxy.actor` ("Someone" while vanished).
- **Ships you walk around in** (`galaxy/Vessel`, `Vessels`): the Planet Cracker (`Cracker`) and wrecks (`Wreck`) are a look out in space
  (`CrackerHull`, `Arms.prop`) plus rooms of real blocks at x 30,000 and up in the same world, 512 blocks for each slot. Whoever is in there is at a
  completely different place than the ship: everything that looks for people or things in space must skip `Vessels.zone(level, pos)`, and what they see
  through the windows is `Vessels.way`. Rooms come from code (`CrackerRooms`, `WreckRooms` in a `Plan`): put `CrackerRooms.VERSION` up when you change
  them, or ships that exist keep the old ones. `Civ.aboard` is what lets someone stay in there after a restart, `Vessel.docked` says which ships are in
  the hangar (the truth after a crash). A vessel only goes through `end`, which brings everyone home and gives their ships back.
  Its shot ends in an `Invasion` with `ship` set (90 seconds, the focus over the planet); one without a ship is from before 1.104.0.
  Over an alien planet that countdown only goes on while someone of the crew is with the ship (`Cracker.manned`) or somebody is on the planet, and they mind from the moment it charges.
- **What a destroyed planet leaves** (`Haul`, `Salvage`): counted chunk by chunk right before each chunk is blown up, and saved together with
  `Planet.counted`, so nothing counts twice after a crash. Everything taken out of a hold or crate saves the galaxy and the player at once.
- **Settings**: a new server setting needs the config field in all five places above, an
  `OS_SETTINGS` entry, a `current()` case, an `applyOsSetting` branch, and the `/help` text in `SolsMod`.
- Restarts on the panel exit with code 1 (the panel restarts it); everything that matters must be saved
  and survive a restart or crash.
- **Code agent** (`agent/`): `/agent`, `/agent-new` and `/agent-stop` talk to SolsBot's code agent website
  (`/api/agent/...`, the same calls its page makes). Its access code lets whoever has it use the code agent, so it's only
  typed in a window (never a command or chat), saved in `config/solsmod-agent.json`, and never logged. Only the account
  Solslfy, by UUID, can use any of it, and `CodeAgent.isOwner` also refuses commands run in their name (`/execute as`,
  signs, the assistant). Keep it that way for anything new there.

## Rules

- **Secrets**: this repo is public. Never commit or build in an OpenRouter key (`sk-or-v1-...`) or any
  token. The AI key lives only in the server's `config/carpetfix.json` (`assistant_key`).
- **Bug check every change before it ships** (the owner asks for this every time): build it, start a
  server, and test the feature for real (see Testing). Say what you tested.
- Every change bumps `version` in `gradle.properties` (patch for fixes and small features).
- Player-facing text is plain and short, in the mod's green/gold chat style; add `/help` text for new
  commands and settings.
- Separate fixes and features go in separate commits.

## Build

Java 25 (Temurin) and the Gradle wrapper. If `java -version` isn't 25:

```
curl -sL https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse -o /tmp/jdk25.tgz && mkdir -p ~/jdk25 && tar xzf /tmp/jdk25.tgz -C ~/jdk25 --strip-components=1
export JAVA_HOME=~/jdk25
```

```
./gradlew build -q
```

The jar is `build/libs/Solsmod-26.2-fabric-<version>.jar`.

## Testing

`src/servertest/` holds the server tests: a real server on a new flat world, with players that connect over TCP and
only know what the server sent them (`TestClient`). It's its own mod and is never in the released jar. Run all of them
before every PR (about 15 minutes), or only the ones with a word in their name (`-Ponly=drop,ranks` for several):

```
./gradlew runServerTest --no-daemon > run/test.log 2>&1; echo $?; grep SOLSTEST run/test.log
./gradlew runServerTest --no-daemon -Ponly=drop > run/test.log 2>&1; echo $?; grep SOLSTEST run/test.log
```

Only one server test runs at a time on a machine: a second one waits its turn. Others may be running theirs on the same VPS, so stop only your own:
end the background command you started, or look at `readlink /proc/<pid>/cwd` first. Exit code 143 means someone stopped yours.

Give it at least 30 minutes (the VPS can be busy), and run it in the background when that's longer than your shell
allows. It exits with 0 only when every test passed. It stops itself when one test takes over 5 minutes.

- **Every bug gets a test that fails first**, every feature gets one too: add a class like `DropTest` and list it in
  `ServerTests`. Look at both sides: what the server has (`t.player(c)`) and what the player sees (`TestClient`: slot,
  held item, dropped items; teach it more packets when a test needs them).
- Test it where people play, not only in the main world: a sub server, its nether, the lobby, and right after
  switching between them, dying and rejoining. `applyState` replaces most of a player there, and everything it sets on
  the server the client must be told too.
- "It works sometimes" means the order of things matters. Don't call a bug gone because it passed once.
- Do in the test what a real client does (it confirms chunks, says when it's loaded, and predicts drops itself). When
  a test fails, first rule out the test: a chunk that's still being made holds back every entity in it, in vanilla too.

`TestClient` joins like a vanilla player (Polymer stand-ins).

**Pictures**: look at everything that's seen in the world, in a real game client, before you say it looks right. `src/pictures`
builds a scene on a server (`SceneServer`: put what you changed in it), joins it and takes pictures (`ClientPictures`), into
`run/pictures/screenshots`. It's never in the released jar either. Needs about 2.5 GB of free memory and a screen: `Xvfb` with Mesa
(`LIBGL_ALWAYS_SOFTWARE=1`) will do, both can be unpacked from their packages without root.

```
./gradlew runPicturesServer --no-daemon        # wait for "PICTURES ready", and stop it when you're done
./gradlew runPictures --no-daemon              # a player with this Solsmod
./gradlew runPictures --no-daemon -Pnomod      # without Solsmod, with the resource pack (add -Pnopack: without it too)
```

Other client-side changes (`src/client`) are checked by compiling (`compileClientJava`) and by the mixin targets in the 26.2
client: say what you didn't see in game.

## Publishing (after your PR is merged into `source`)

The merge doesn't publish anything. In the turn that tells you it's merged:

1. Check out the merged `source`, build it (`./gradlew build -q --no-daemon`: an idle daemon keeps ~800 MB for hours).
2. Check the jar before step 3, in a command of its own: unpack it into an empty folder with `$JAVA_HOME/bin/jar xf <full path of the jar>`
   (the VPS has no `unzip`), and make sure `grep -rl sk-or-v1` finds nothing, there's no `servertest` or `pictures`
   class, and `fabric.mod.json` has the new version.
3. On `main`: add the jar to `jars/`, write `latest.json` with the version, `jars/<file>` and its
   sha256 (`sha256sum`), commit "<version>: <what changed>" and push to `main`.
4. Check `https://raw.githubusercontent.com/Solslfy/solsmod-releases/main/latest.json` shows it.

Servers and clients then update by themselves (the server restarts onto it, with a countdown when
players are on).
