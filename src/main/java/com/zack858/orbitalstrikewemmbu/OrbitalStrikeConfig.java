package com.zack858.orbitalstrikewemmbu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OrbitalStrikeConfig {
    /** Where these settings are kept: config/carpetfix.json for the server, or a sub server's own file. */
    private Path path;

    public OrbitalStrikeConfig() {
        this.path = FabricLoader.getInstance().getConfigDir().resolve("carpetfix.json");
    }

    public OrbitalStrikeConfig(Path path) {
        this.path = path;
    }

    /** A sub server's own settings: the assistant (and its key) always come from the server's main settings. */
    private OrbitalStrikeConfig main() {
        OrbitalStrikeConfig m = OrbitalStrikeWemmbuMod.mainConfig();
        return m == null || m == this ? null : m;
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("orbitalstrike-config");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("carpetfix.json");
    private Map<Item, Integer> nukeIngredients = new HashMap<>();
    private Map<Item, Integer> witherNukeIngredients = new HashMap<>();
    private Map<Item, Integer> witherStabIngredients = new HashMap<>();
    private Map<Item, Integer> stabIngredients = new HashMap<>();
    private int creativeCooldown = 500;
    private boolean recipeEnabled = false;
    private double rodDelay = 0.0;
    private boolean deathBanEnabled = false;
    private String banMessage = "You Died! You have been Banned for %death.ban.duration%.";
    private String banDuration = "-1";
    private int banDelay = 0;
    private int deathsUntilBan = 1;
    private boolean reviveBan = true;
    private boolean proximityMessagesEnabled = false;
    private double proximityRange = 500.0;
    private double deathSoundRange = 500.0;
    private String deathSound = "minecraft:entity.wither.spawn";
    private double arrowVelocity = 1500.0;
    private String railgunDelay = "4s";
    private boolean rodVanishing = false;
    private boolean pearlsKeepOnDeath = false;
    private boolean detectorBlink = true;
    private boolean detectorRecipe = false;
    private int detectorPulseTicks = 20;
    private boolean detectorSettingsMoved = false;
    private boolean fastHoppers = true;
    private boolean hopperBlink = true;
    private double guardianRadius = 50.0;
    private boolean showRadiusGuardian = false;
    private boolean guardianClearOnLeave = false;
    private boolean npcSmartShield = false;
    private boolean npcAttackAll = false;
    private boolean npcDropItems = true;
    private boolean assistantEnabled = false;
    private String npcDig = "natural";
    private String assistantKey = "";
    private String assistantModel = "deepseek/deepseek-chat";
    private String assistantBuildModel = "anthropic/claude-sonnet-5.5";
    private double npcGuardRadius = 16.0;
    private boolean rodUnbreakable = false;
    private double rodBreakDelay = 0.0;
    private double rodReelDelay = 0.0;
    private String witherStabMode = "bedrock";
    private boolean pearlDropTotemSound = true;
    private int pearlDropNpcsPerClick = 1;
    private boolean pearlDropDetectorRod = false;
    private boolean pearlDropReplaceNpcs = false;
    private boolean pearlDropRodCount = true;
    private boolean pearlDropFreshNpcs = false;
    private boolean npcTabList = false;
    private int npcViewLimit = 2000;
    private boolean clearLava = true;
    private boolean foxKeepSwords = true;
    private String npcBehavior = "idle";
    private boolean deathSoundEnabled = true;

    public void load() {
        try {
            if (Files.exists(this.path)) {
                try (Reader reader = new FileReader(this.path.toFile())) {
                    OrbitalStrikeConfig.ConfigData data = GSON.fromJson(reader, OrbitalStrikeConfig.ConfigData.class);
                    if (data == null) {
                        LOGGER.warn("Config file is empty or invalid, using defaults");
                        this.createDefaultConfig();
                        return;
                    }

                    this.creativeCooldown = data.creative_cooldown_seconds;
                    this.recipeEnabled = data.recipe_enabled;
                    this.rodDelay = data.rod_delay_seconds;
                    this.deathBanEnabled = data.death_ban_enabled;
                    this.banMessage = data.ban_message;
                    this.banDuration = data.ban_duration;
                    this.banDelay = data.ban_delay;
                    this.deathsUntilBan = data.deaths_until_ban;
                    this.reviveBan = data.revive_ban;
                    this.proximityMessagesEnabled = data.proximity_messages_enabled;
                    this.proximityRange = data.proximity_range;
                    this.deathSoundRange = data.death_sound_range;
                    this.deathSound = data.death_sound;
                    this.arrowVelocity = data.arrow_velocity;
                    this.railgunDelay = data.railgun_delay;
                    this.rodVanishing = data.rod_vanishing;
                    this.pearlsKeepOnDeath = data.pearls_keep_on_death;
                    this.detectorBlink = data.detector_blink;
                    this.detectorRecipe = data.detector_recipe;
                    this.detectorPulseTicks = Math.max(1, data.detector_pulse_ticks);
                    this.detectorSettingsMoved = data.detector_settings_moved;
                    this.fastHoppers = data.fast_hoppers;
                    this.hopperBlink = data.hopper_blink;
                    this.guardianRadius = data.guardian_radius > 0.0 ? data.guardian_radius : 50.0;
                    this.showRadiusGuardian = data.show_radius_guardian;
                    this.guardianClearOnLeave = data.guardian_clear_on_leave;
                    this.npcSmartShield = data.npc_smart_shield;
                    this.npcAttackAll = data.npc_attack_all;
                    this.npcDropItems = data.npc_drop_items;
                    this.assistantEnabled = data.assistant_enabled;
                    this.npcDig = data.npc_dig == null ? "natural" : data.npc_dig;
                    this.assistantKey = data.assistant_key == null ? "" : data.assistant_key;
                    this.assistantModel = data.assistant_model != null && !data.assistant_model.isBlank() ? data.assistant_model : "deepseek/deepseek-chat";
                    this.assistantBuildModel = data.assistant_build_model != null && !data.assistant_build_model.isBlank()
                        ? data.assistant_build_model
                        : "anthropic/claude-sonnet-5.5";
                    this.npcGuardRadius = data.npc_guard_radius > 0.0 ? data.npc_guard_radius : 16.0;
                    this.rodUnbreakable = data.rod_unbreakable;
                    this.rodBreakDelay = data.rod_break_delay;
                    this.rodReelDelay = Math.max(0.0, data.rod_reel_delay);
                    this.witherStabMode = "crater".equals(data.wither_stab_mode) ? "crater" : "bedrock";
                    this.pearlDropTotemSound = data.pearl_drop_totem_sound;
                    this.pearlDropNpcsPerClick = Math.max(1, Math.min(50, data.pearl_drop_npcs_per_click));
                    this.pearlDropDetectorRod = data.pearl_drop_detector_rod;
                    this.pearlDropReplaceNpcs = data.pearl_drop_replace_npcs;
                    this.pearlDropRodCount = data.pearl_drop_rod_count;
                    this.pearlDropFreshNpcs = data.pearl_drop_fresh_npcs;
                    this.npcTabList = data.npc_tab_list;
                    this.npcViewLimit = Math.max(100, Math.min(20000, data.npc_view_limit));
                    this.clearLava = data.clear_lava;
                    this.foxKeepSwords = data.fox_keep_swords;
                    this.npcBehavior = List.of("idle", "walk", "fight", "chungie", "wedge", "life").contains(data.npc_behavior) ? data.npc_behavior : "idle";
                    this.deathSoundEnabled = data.death_sound_enabled;
                    this.nukeIngredients.clear();

                    for (OrbitalStrikeConfig.ConfigData.IngredientEntry entry : data.N_S) {
                        Item item = this.parseItem(entry.material);
                        if (item != null) {
                            this.nukeIngredients.put(item, entry.amount);
                        }
                    }

                    this.stabIngredients.clear();

                    for (OrbitalStrikeConfig.ConfigData.IngredientEntry entryx : data.S_S) {
                        Item item = this.parseItem(entryx.material);
                        if (item != null) {
                            this.stabIngredients.put(item, entryx.amount);
                        }
                    }

                    this.witherNukeIngredients.clear();

                    for (OrbitalStrikeConfig.ConfigData.IngredientEntry entryxx : data.W_N) {
                        Item item = this.parseItem(entryxx.material);
                        if (item != null) {
                            this.witherNukeIngredients.put(item, entryxx.amount);
                        }
                    }

                    this.witherStabIngredients.clear();

                    for (OrbitalStrikeConfig.ConfigData.IngredientEntry entryxxx : data.W_S) {
                        Item item = this.parseItem(entryxxx.material);
                        if (item != null) {
                            this.witherStabIngredients.put(item, entryxxx.amount);
                        }
                    }

                    if (this.witherStabIngredients.isEmpty()) {
                        this.setDefaultWitherStabIngredients();
                        this.save();
                    }

                    if (this.witherNukeIngredients.isEmpty()) {
                        this.setDefaultWitherNukeIngredients();
                        this.save();
                    }
                }

                return;
            }

            LOGGER.info("Config file not found, creating default config...");
            this.createDefaultConfig();
        } catch (Exception var8) {
            LOGGER.error("Failed to load config, using defaults", var8);
            // keep the file that didn't load, so saving the defaults later doesn't wipe the settings for good
            try {
                Files.copy(this.path, this.path.resolveSibling("carpetfix.broken-" + System.currentTimeMillis() + ".json"));
            } catch (Exception ignored) {
            }
            this.loadDefaults();
        }
    }

    public void save() {
        try {
            OrbitalStrikeConfig.ConfigData data = new OrbitalStrikeConfig.ConfigData();
            data.creative_cooldown_seconds = this.creativeCooldown;
            data.recipe_enabled = this.recipeEnabled;
            data.rod_delay_seconds = this.rodDelay;
            data.death_ban_enabled = this.deathBanEnabled;
            data.ban_message = this.banMessage;
            data.ban_duration = this.banDuration;
            data.ban_delay = this.banDelay;
            data.deaths_until_ban = this.deathsUntilBan;
            data.revive_ban = this.reviveBan;
            data.proximity_messages_enabled = this.proximityMessagesEnabled;
            data.proximity_range = this.proximityRange;
            data.death_sound_range = this.deathSoundRange;
            data.death_sound = this.deathSound;
            data.arrow_velocity = this.arrowVelocity;
            data.railgun_delay = this.railgunDelay;
            data.rod_vanishing = this.rodVanishing;
            data.pearls_keep_on_death = this.pearlsKeepOnDeath;
            data.detector_blink = this.detectorBlink;
            data.detector_recipe = this.detectorRecipe;
            data.detector_pulse_ticks = this.detectorPulseTicks;
            data.detector_settings_moved = this.detectorSettingsMoved;
            data.fast_hoppers = this.fastHoppers;
            data.hopper_blink = this.hopperBlink;
            data.guardian_radius = this.guardianRadius;
            data.show_radius_guardian = this.showRadiusGuardian;
            data.guardian_clear_on_leave = this.guardianClearOnLeave;
            data.npc_smart_shield = this.npcSmartShield;
            data.npc_attack_all = this.npcAttackAll;
            data.npc_drop_items = this.npcDropItems;
            data.assistant_enabled = this.assistantEnabled;
            data.npc_dig = this.npcDig;
            data.assistant_key = this.main() == null ? this.assistantKey : ""; // the key only ever lives in the main settings
            data.assistant_model = this.assistantModel;
            data.assistant_build_model = this.assistantBuildModel;
            data.npc_guard_radius = this.npcGuardRadius;
            data.rod_unbreakable = this.rodUnbreakable;
            data.rod_break_delay = this.rodBreakDelay;
            data.rod_reel_delay = this.rodReelDelay;
            data.wither_stab_mode = this.witherStabMode;
            data.pearl_drop_totem_sound = this.pearlDropTotemSound;
            data.pearl_drop_npcs_per_click = this.pearlDropNpcsPerClick;
            data.pearl_drop_detector_rod = this.pearlDropDetectorRod;
            data.pearl_drop_replace_npcs = this.pearlDropReplaceNpcs;
            data.pearl_drop_rod_count = this.pearlDropRodCount;
            data.pearl_drop_fresh_npcs = this.pearlDropFreshNpcs;
            data.npc_tab_list = this.npcTabList;
            data.npc_view_limit = this.npcViewLimit;
            data.clear_lava = this.clearLava;
            data.fox_keep_swords = this.foxKeepSwords;
            data.npc_behavior = this.npcBehavior;
            data.death_sound_enabled = this.deathSoundEnabled;

            for (Entry<Item, Integer> entry : this.nukeIngredients.entrySet()) {
                String itemId = BuiltInRegistries.ITEM.getKey(entry.getKey()).toString();
                data.N_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry(itemId, entry.getValue()));
            }

            for (Entry<Item, Integer> entry : this.stabIngredients.entrySet()) {
                String itemId = BuiltInRegistries.ITEM.getKey(entry.getKey()).toString();
                data.S_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry(itemId, entry.getValue()));
            }

            for (Entry<Item, Integer> entry : this.witherStabIngredients.entrySet()) {
                String itemId = BuiltInRegistries.ITEM.getKey(entry.getKey()).toString();
                data.W_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry(itemId, entry.getValue()));
            }

            for (Entry<Item, Integer> entry : this.witherNukeIngredients.entrySet()) {
                String itemId = BuiltInRegistries.ITEM.getKey(entry.getKey()).toString();
                data.W_N.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry(itemId, entry.getValue()));
            }

            try (Writer writer = new FileWriter(this.path.toFile())) {
                GSON.toJson(data, writer);
            }
        } catch (Exception var7) {
            LOGGER.error("Failed to save config", var7);
        }
    }

    private void createDefaultConfig() {
        try {
            OrbitalStrikeConfig.ConfigData data = new OrbitalStrikeConfig.ConfigData();
            data.creative_cooldown_seconds = 500;
            data.recipe_enabled = false;
            data.rod_delay_seconds = 0.0;
            data.death_ban_enabled = false;
            data.ban_message = "You Died! You have been Banned for %death.ban.duration%.";
            data.ban_duration = "-1";
            data.ban_delay = 0;
            data.deaths_until_ban = 1;
            data.revive_ban = true;
            data.proximity_messages_enabled = false;
            data.proximity_range = 500.0;
            data.death_sound_range = 500.0;
            data.death_sound = "minecraft:entity.wither.spawn";
            data.arrow_velocity = 1500.0;
            data.railgun_delay = "4s";
            data.N_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:tnt", 16));
            data.N_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:netherite_block", 1));
            data.N_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:redstone_block", 1));
            data.S_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:tnt", 7));
            data.S_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:netherite_block", 1));
            data.S_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:diamond", 1));
            data.W_N.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:nether_star", 1));
            data.W_N.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:tnt", 16));
            data.W_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:nether_star", 1));
            data.W_S.add(new OrbitalStrikeConfig.ConfigData.IngredientEntry("minecraft:tnt", 4));

            try (Writer writer = new FileWriter(this.path.toFile())) {
                GSON.toJson(data, writer);
            }

            this.loadDefaults();
        } catch (Exception var7) {
            LOGGER.error("Failed to create default config", var7);
            this.loadDefaults();
        }
    }

    private void loadDefaults() {
        this.creativeCooldown = 500;
        this.recipeEnabled = false;
        this.rodDelay = 0.0;
        this.deathBanEnabled = false;
        this.banMessage = "You Died! You have been Banned for %death.ban.duration%.";
        this.banDuration = "-1";
        this.banDelay = 0;
        this.deathsUntilBan = 1;
        this.reviveBan = true;
        this.proximityMessagesEnabled = false;
        this.proximityRange = 500.0;
        this.deathSoundRange = 500.0;
        this.deathSound = "minecraft:entity.wither.spawn";
        this.arrowVelocity = 1500.0;
        this.railgunDelay = "4s";
        this.rodVanishing = false;
        this.pearlsKeepOnDeath = false;
        this.detectorBlink = true;
        this.detectorRecipe = false;
        this.detectorPulseTicks = 20;
        this.fastHoppers = true;
        this.hopperBlink = true;
        this.guardianRadius = 50.0;
        this.showRadiusGuardian = false;
        this.guardianClearOnLeave = false;
        this.npcSmartShield = false;
        this.npcAttackAll = false;
        this.npcDropItems = true;
        this.npcGuardRadius = 16.0;
        this.rodUnbreakable = false;
        this.rodBreakDelay = 0.0;
        this.rodReelDelay = 0.0;
        this.witherStabMode = "bedrock";
        this.pearlDropTotemSound = true;
        this.pearlDropNpcsPerClick = 1;
        this.pearlDropDetectorRod = false;
        this.pearlDropReplaceNpcs = false;
        this.pearlDropRodCount = true;
        this.pearlDropFreshNpcs = false;
        this.npcTabList = false;
        this.npcViewLimit = 2000;
        this.clearLava = true;
        this.foxKeepSwords = true;
        this.npcBehavior = "idle";
        this.deathSoundEnabled = true;
        this.nukeIngredients.clear();
        this.nukeIngredients.put(Items.TNT, 16);
        this.nukeIngredients.put(Items.NETHERITE_BLOCK, 1);
        this.nukeIngredients.put(Items.REDSTONE_BLOCK, 1);
        this.stabIngredients.clear();
        this.stabIngredients.put(Items.TNT, 7);
        this.stabIngredients.put(Items.NETHERITE_BLOCK, 1);
        this.stabIngredients.put(Items.DIAMOND, 1);
        this.setDefaultWitherNukeIngredients();
        this.setDefaultWitherStabIngredients();
    }

    private void setDefaultWitherStabIngredients() {
        this.witherStabIngredients.clear();
        this.witherStabIngredients.put(Items.NETHER_STAR, 1);
        this.witherStabIngredients.put(Items.TNT, 4);
    }

    public Map<Item, Integer> getWitherStabIngredients() {
        return this.witherStabIngredients;
    }

    private void setDefaultWitherNukeIngredients() {
        this.witherNukeIngredients.clear();
        this.witherNukeIngredients.put(Items.NETHER_STAR, 1);
        this.witherNukeIngredients.put(Items.TNT, 16);
    }

    public Map<Item, Integer> getWitherNukeIngredients() {
        return this.witherNukeIngredients;
    }

    private Item parseItem(String materialName) {
        try {
            if (materialName.contains(":")) {
                return BuiltInRegistries.ITEM.getValue(Identifier.parse(materialName));
            } else {
                String lowercase = materialName.toLowerCase();
                Item item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("minecraft", lowercase));
                return item != Items.AIR ? item : null;
            }
        } catch (Exception var4) {
            return null;
        }
    }

    public Map<Item, Integer> getNukeIngredients() {
        return this.nukeIngredients;
    }

    public Map<Item, Integer> getStabIngredients() {
        return this.stabIngredients;
    }

    public int getCreativeCooldown() {
        return this.creativeCooldown;
    }

    public boolean isRecipeEnabled() {
        return this.recipeEnabled;
    }

    public void setRecipeEnabled(boolean enabled) {
        this.recipeEnabled = enabled;
    }

    public double getRodDelay() {
        return this.rodDelay;
    }

    public void setRodDelay(double delay) {
        this.rodDelay = delay;
    }

    public boolean isDeathBanEnabled() {
        return this.deathBanEnabled;
    }

    public void setDeathBanEnabled(boolean enabled) {
        this.deathBanEnabled = enabled;
    }

    public String getBanMessage() {
        return this.banMessage;
    }

    public String getBanDuration() {
        return this.banDuration;
    }

    /** Dying too often only kicks (in a sub server: back to the lobby); nobody stays banned. */
    public boolean isDeathBanKickOnly() {
        return this.banDuration.equals("-2");
    }

    public void setBanDuration(String duration) {
        this.banDuration = duration;
    }

    public long parseBanDurationToMillis(String duration) {
        if (duration.equals("-2")) {
            return -2L;
        } else if (duration.equals("-1")) {
            return -1L;
        } else {
            try {
                String timeStr = duration.toLowerCase().trim();
                if (timeStr.matches("\\d+[smhd]")) {
                    int value = Integer.parseInt(timeStr.substring(0, timeStr.length() - 1));
                    char unit = timeStr.charAt(timeStr.length() - 1);
                    switch (unit) {
                        case 'd':
                            return value * 24L * 60L * 60L * 1000L;
                        case 'h':
                            return value * 60L * 60L * 1000L;
                        case 'm':
                            return value * 60L * 1000L;
                        case 's':
                            return value * 1000L;
                    }
                }
            } catch (Exception var5) {
            }

            return -1L;
        }
    }

    public String formatBanDuration(String duration) {
        if (duration.equals("-2")) {
            return "Kicked";
        } else if (duration.equals("-1")) {
            return "Permanent";
        } else {
            try {
                String timeStr = duration.toLowerCase().trim();
                if (timeStr.matches("\\d+[smhd]")) {
                    int value = Integer.parseInt(timeStr.substring(0, timeStr.length() - 1));
                    char unit = timeStr.charAt(timeStr.length() - 1);
                    switch (unit) {
                        case 'd':
                            return value + (value == 1 ? " Day" : " Days");
                        case 'h':
                            return value + (value == 1 ? " Hour" : " Hours");
                        case 'm':
                            return value + (value == 1 ? " Minute" : " Minutes");
                        case 's':
                            return value + (value == 1 ? " Second" : " Seconds");
                    }
                }
            } catch (Exception var5) {
            }

            return "Permanent";
        }
    }

    public int getBanDelay() {
        return this.banDelay;
    }

    public int getDeathsUntilBan() {
        return this.deathsUntilBan;
    }

    public boolean isReviveBan() {
        return this.reviveBan;
    }

    public void setReviveBan(boolean enabled) {
        this.reviveBan = enabled;
    }

    public boolean isProximityMessagesEnabled() {
        return this.proximityMessagesEnabled;
    }

    public void setProximityMessagesEnabled(boolean enabled) {
        this.proximityMessagesEnabled = enabled;
    }

    public double getProximityRange() {
        return this.proximityRange;
    }

    public void setProximityRange(double range) {
        this.proximityRange = range;
    }

    public double getDeathSoundRange() {
        return this.deathSoundRange;
    }

    public void setDeathSoundRange(double range) {
        this.deathSoundRange = range;
    }

    public String getDeathSound() {
        return this.deathSound;
    }

    public void setDeathSound(String sound) {
        this.deathSound = sound;
    }

    public double getArrowVelocity() {
        return this.arrowVelocity;
    }

    public void setArrowVelocity(double velocity) {
        this.arrowVelocity = velocity;
    }

    public String getRailgunDelay() {
        return this.railgunDelay;
    }

    public void setRailgunDelay(String delay) {
        this.railgunDelay = delay;
    }

    public boolean isDeathSoundEnabled() {
        return this.deathSoundEnabled;
    }

    public void setDeathSoundEnabled(boolean enabled) {
        this.deathSoundEnabled = enabled;
    }

    public boolean isPearlDropTotemSound() {
        return this.pearlDropTotemSound;
    }

    public void setPearlDropTotemSound(boolean on) {
        this.pearlDropTotemSound = on;
    }

    public int getPearlDropNpcsPerClick() {
        return this.pearlDropNpcsPerClick;
    }

    public void setPearlDropNpcsPerClick(int n) {
        this.pearlDropNpcsPerClick = n;
    }

    public String getNpcBehavior() {
        return this.npcBehavior;
    }

    public void setNpcBehavior(String mode) {
        this.npcBehavior = mode;
    }

    public boolean isFoxKeepSwords() {
        return this.foxKeepSwords;
    }

    public void setFoxKeepSwords(boolean on) {
        this.foxKeepSwords = on;
    }

    /** With a big crowd of NPCs, how many (the nearest) each player is sent. */
    public int getNpcViewLimit() {
        return this.npcViewLimit;
    }

    public void setNpcViewLimit(int n) {
        this.npcViewLimit = n;
    }

    public boolean isNpcTabList() {
        return this.npcTabList;
    }

    public void setNpcTabList(boolean on) {
        this.npcTabList = on;
    }

    public boolean isClearLava() {
        return this.clearLava;
    }

    public void setClearLava(boolean on) {
        this.clearLava = on;
    }

    public boolean isPearlDropFreshNpcs() {
        return this.pearlDropFreshNpcs;
    }

    public void setPearlDropFreshNpcs(boolean on) {
        this.pearlDropFreshNpcs = on;
    }

    public boolean isPearlDropRodCount() {
        return this.pearlDropRodCount;
    }

    public void setPearlDropRodCount(boolean on) {
        this.pearlDropRodCount = on;
    }

    public boolean isPearlDropReplaceNpcs() {
        return this.pearlDropReplaceNpcs;
    }

    public void setPearlDropReplaceNpcs(boolean on) {
        this.pearlDropReplaceNpcs = on;
    }

    public boolean isPearlDropDetectorRod() {
        return this.pearlDropDetectorRod;
    }

    public void setPearlDropDetectorRod(boolean on) {
        this.pearlDropDetectorRod = on;
    }

    public String getWitherStabMode() {
        return this.witherStabMode;
    }

    public void setWitherStabMode(String mode) {
        this.witherStabMode = mode;
    }

    public double getRodReelDelay() {
        return this.rodReelDelay;
    }

    public void setRodReelDelay(double seconds) {
        this.rodReelDelay = seconds;
    }

    public double getRodBreakDelay() {
        return this.rodBreakDelay;
    }

    public void setRodBreakDelay(double seconds) {
        this.rodBreakDelay = seconds;
    }

    public boolean isRodUnbreakable() {
        return this.rodUnbreakable;
    }

    public void setRodUnbreakable(boolean enabled) {
        this.rodUnbreakable = enabled;
    }

    public boolean isRodVanishing() {
        return this.rodVanishing;
    }

    public void setRodVanishing(boolean enabled) {
        this.rodVanishing = enabled;
    }

    public double getNpcGuardRadius() {
        return this.npcGuardRadius;
    }

    public void setNpcGuardRadius(double r) {
        this.npcGuardRadius = r;
    }

    public String getNpcDig() {
        return this.npcDig;
    }

    public void setNpcDig(String mode) {
        this.npcDig = mode;
    }

    public boolean isAssistantEnabled() {
        return this.main() != null ? this.main().isAssistantEnabled() : this.assistantEnabled;
    }

    public void setAssistantEnabled(boolean enabled) {
        if (this.main() != null) {
            this.main().setAssistantEnabled(enabled);
            this.main().save();
            return;
        }
        this.assistantEnabled = enabled;
    }

    public String getAssistantKey() {
        return this.main() != null ? this.main().getAssistantKey() : this.assistantKey;
    }

    public String getAssistantBuildModel() {
        return this.main() != null ? this.main().getAssistantBuildModel() : this.assistantBuildModel;
    }

    public void setAssistantBuildModel(String model) {
        if (this.main() != null) {
            this.main().setAssistantBuildModel(model);
            this.main().save();
            return;
        }
        this.assistantBuildModel = model;
    }

    public String getAssistantModel() {
        return this.main() != null ? this.main().getAssistantModel() : this.assistantModel;
    }

    public void setAssistantModel(String model) {
        if (this.main() != null) {
            this.main().setAssistantModel(model);
            this.main().save();
            return;
        }
        this.assistantModel = model;
    }

    public boolean isNpcDropItems() {
        return this.npcDropItems;
    }

    public void setNpcDropItems(boolean enabled) {
        this.npcDropItems = enabled;
    }

    public boolean isNpcAttackAll() {
        return this.npcAttackAll;
    }

    public void setNpcAttackAll(boolean enabled) {
        this.npcAttackAll = enabled;
    }

    public boolean isNpcSmartShield() {
        return this.npcSmartShield;
    }

    public void setNpcSmartShield(boolean enabled) {
        this.npcSmartShield = enabled;
    }

    public double getGuardianRadius() {
        return this.guardianRadius;
    }

    public void setGuardianRadius(double r) {
        this.guardianRadius = r;
    }

    public boolean isGuardianClearOnLeave() {
        return this.guardianClearOnLeave;
    }

    public void setGuardianClearOnLeave(boolean on) {
        this.guardianClearOnLeave = on;
    }

    public boolean isShowRadiusGuardian() {
        return this.showRadiusGuardian;
    }

    public void setShowRadiusGuardian(boolean on) {
        this.showRadiusGuardian = on;
    }

    public boolean isHopperBlink() {
        return this.hopperBlink;
    }

    public void setHopperBlink(boolean enabled) {
        this.hopperBlink = enabled;
    }

    public boolean isFastHoppers() {
        return this.fastHoppers;
    }

    public void setFastHoppers(boolean enabled) {
        this.fastHoppers = enabled;
    }

    public int getDetectorPulseTicks() {
        return this.detectorPulseTicks;
    }

    public void setDetectorPulseTicks(int ticks) {
        this.detectorPulseTicks = Math.max(1, ticks);
    }

    public boolean isDetectorSettingsMoved() {
        return this.detectorSettingsMoved;
    }

    public void setDetectorSettingsMoved(boolean moved) {
        this.detectorSettingsMoved = moved;
    }

    public boolean isDetectorRecipe() {
        return this.detectorRecipe;
    }

    public void setDetectorRecipe(boolean enabled) {
        this.detectorRecipe = enabled;
    }

    public boolean isDetectorBlink() {
        return this.detectorBlink;
    }

    public void setDetectorBlink(boolean enabled) {
        this.detectorBlink = enabled;
    }

    public boolean isPearlsKeepOnDeath() {
        return this.pearlsKeepOnDeath;
    }

    public void setPearlsKeepOnDeath(boolean enabled) {
        this.pearlsKeepOnDeath = enabled;
    }

    public long parseRailgunDelayToMillis(String delay) {
        try {
            String timeStr = delay.toLowerCase().trim();
            if (timeStr.matches("\\d+[sm]")) {
                int value = Integer.parseInt(timeStr.substring(0, timeStr.length() - 1));
                char unit = timeStr.charAt(timeStr.length() - 1);
                switch (unit) {
                    case 'm':
                        return value * 60L * 1000L;
                    case 's':
                        return value * 1000L;
                }
            }
        } catch (Exception var5) {
        }

        return 4000L;
    }

    public static class ConfigData {
        public int creative_cooldown_seconds = 500;
        public boolean recipe_enabled = false;
        public double rod_delay_seconds = 0.0;
        public List<OrbitalStrikeConfig.ConfigData.IngredientEntry> N_S = new ArrayList<>();
        public List<OrbitalStrikeConfig.ConfigData.IngredientEntry> W_N = new ArrayList<>();
        public List<OrbitalStrikeConfig.ConfigData.IngredientEntry> W_S = new ArrayList<>();
        public List<OrbitalStrikeConfig.ConfigData.IngredientEntry> S_S = new ArrayList<>();
        public boolean death_ban_enabled = false;
        public String ban_message = "You Died! You have been Banned for %death.ban.duration%.";
        public String ban_duration = "-1";
        public int ban_delay = 0;
        public int deaths_until_ban = 1;
        public boolean revive_ban = true;
        public boolean proximity_messages_enabled = false;
        public double proximity_range = 500.0;
        public double death_sound_range = 500.0;
        public String death_sound = "minecraft:entity.wither.spawn";
        public double arrow_velocity = 1500.0;
        public String railgun_delay = "4s";
        public boolean rod_vanishing = false;
        public boolean pearls_keep_on_death = false;
        public boolean detector_blink = true;
        public boolean detector_recipe = false;
        public int detector_pulse_ticks = 20;
        public boolean detector_settings_moved = false;
        public boolean fast_hoppers = true;
        public boolean hopper_blink = true;
        public double guardian_radius = 50.0;
        public boolean show_radius_guardian = false;
        public boolean guardian_clear_on_leave = false;
        public boolean npc_smart_shield = false;
        public boolean npc_attack_all = false;
        public boolean npc_drop_items = true;
        public boolean assistant_enabled = false;
        public String npc_dig = "natural";
        public String assistant_key = "";
        public String assistant_model = "deepseek/deepseek-chat";
        public String assistant_build_model = "anthropic/claude-sonnet-5.5";
        public double npc_guard_radius = 16.0;
        public boolean rod_unbreakable = false;
        public double rod_break_delay = 0.0;
        public double rod_reel_delay = 0.0;
        public String wither_stab_mode = "bedrock";
        public boolean pearl_drop_totem_sound = true;
        public int pearl_drop_npcs_per_click = 1;
        public boolean pearl_drop_detector_rod = false;
        public boolean pearl_drop_replace_npcs = false;
        public boolean pearl_drop_rod_count = true;
        public boolean pearl_drop_fresh_npcs = false;
        public boolean npc_tab_list = false;
        public int npc_view_limit = 2000;
        public boolean clear_lava = true;
        public boolean fox_keep_swords = true;
        public String npc_behavior = "idle";
        public boolean death_sound_enabled = true;

        public static class IngredientEntry {
            public String material;
            public int amount;

            public IngredientEntry() {
            }

            public IngredientEntry(String material, int amount) {
                this.material = material;
                this.amount = amount;
            }
        }
    }
}
