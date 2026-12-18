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
  `/tpa`, backups, disguise, world export/import, per-sub settings), `pearl/` (Pearl Drop, NPCs),
  `copycat/`, `sorter/` (sorter hopper), `autodropper/`, `sensor/`, `glass/`, `guardian/`, `pulse/`,
  `assistant/` (AI assistant NPC, `AssistantPlayer` + `FakeConnection` fake players).
- `dev/stone/eventdetector/`: Event Detector. `com/stone/wirelessredstone/`: Wireless Redstone.
- `com/zack858/orbitalstrikewemmbu/`: Orbital Strike, and **`OrbitalStrikeConfig`**, which holds
  every server setting (`config/carpetfix.json`; field, `ConfigData` key, `load`, `save`,
  `loadDefaults`, getter/setter). `OrbitalStrikeCommands.applyOsSetting` changes them.
- Mixins: `src/main/resources/solsmod.mixins.json`, `solsmod.client.mixins.json`.

## How it works (things that bite)

- **Polymer**: the server works for vanilla clients too. A client with Solsmod sends its version and a
  fingerprint (every Solsmod registry entry, block state and `SolsPolymer.PROTOCOL`). Same version or same
  fingerprint = it gets the real blocks; otherwise vanilla stand-ins. Adding or changing a block, item or
  block state changes the fingerprint, so old clients see stand-ins until they update. Keep new client
  features working when the server doesn't have them (and the other way round): check
  `ServerPlayNetworking.canSend` before sending a payload.
- **Sub servers** are Fantasy runtime worlds `solsmod:sub_<name>[_nether|_end]`, each with its own player
  state and its own settings file (`world/solsmod/subservers/settings/<name>.json`). `getConfig()` returns
  the settings of the sub server in context: wrap code that runs outside a level tick or packet in
  `SubSettings.enter(level)` / `restore(before)`. The lobby is protected (no break/place/damage/hunger
  for non-builders).
- **Settings**: a new server setting needs the config field in all five places above, an
  `OS_SETTINGS` entry, a `current()` case, an `applyOsSetting` branch, and the `/help` text in `SolsMod`.
- Restarts on the panel exit with code 1 (the panel restarts it); everything that matters must be saved
  and survive a restart or crash.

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

Add a throwaway `src/main/java/dev/stone/solsmod/SolsTest.java` with `public static void register()` that
starts a thread on `ServerLifecycleEvents.SERVER_STARTED`, sets things up with `server.execute(...)`, runs
commands with `server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "...")`,
adds fake players with `AssistantPlayer` + `AssistantPlayer.FakeConnection`, and logs results with a
unique prefix. Hook it in temporarily (`FoxCannon.register();` → `FoxCannon.register(); SolsTest.register();`
in `SolsMod`), then:

```
P_SERVER_UUID=t timeout 400 ./gradlew runServer --args="nogui" -q > test.log 2>&1; grep MYTEST test.log
```

(`run/eula.txt` needs `eula=true`, `run/server.properties` `online-mode=false`.) Remove `SolsTest` and its
hook before committing. Client-side changes can only be checked by compiling (`compileClientJava`) and
checking mixin targets against the 26.2 client: say that they weren't tested in game.

## Publishing (after your PR is merged into `source`)

The merge doesn't publish anything. In the turn that tells you it's merged:

1. Check out the merged `source`, build it (`./gradlew build -q`).
2. Check the jar: unzip it and make sure `grep -rl sk-or-v1` finds nothing, there's no `SolsTest`
   class, and `fabric.mod.json` has the new version.
3. On `main`: add the jar to `jars/`, write `latest.json` with the version, `jars/<file>` and its
   sha256 (`sha256sum`), commit "<version>: <what changed>" and push to `main`.
4. Check `https://raw.githubusercontent.com/Solslfy/solsmod-releases/main/latest.json` shows it.

Servers and clients then update by themselves (the server restarts onto it, with a countdown when
players are on).
