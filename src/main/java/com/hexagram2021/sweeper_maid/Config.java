package com.hexagram2021.sweeper_maid;

import java.io.File;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraftforge.common.config.Configuration;

/**
 * Configuration of the 1.7.10 port. Keys, defaults and messages mirror the
 * original 1.20.2+ mod so an existing config can be migrated by hand.
 */
public final class Config {

    public static final String CATEGORY = "sweeper_maid-common-config";

    public static int ITEM_SWEEP_INTERVAL;
    public static int ITEM_OVERLOAD_THRESHOLD;
    public static String OVERLOAD_MESSAGE;
    public static Set<String> extraEntityTypesSet = new HashSet<String>();
    public static Set<String> itemWhitelistSet = new HashSet<String>();
    public static Set<String> itemBlacklistSet = new HashSet<String>();
    public static String MESSAGE_AFTER_SWEEP;
    public static String MESSAGE_BEFORE_SWEEP_15_30_60;
    public static String MESSAGE_BEFORE_SWEEP_1_10;
    public static String MESSAGE_WRONG_DUSTBIN;
    public static String MESSAGE_SUCCESSFULLY_POUR;
    public static String DUSTBIN_NAME;
    public static int DUSTBIN_COUNT;
    public static String CHAT_MESSAGE_AFTER_SWEEP;
    public static int PERMISSION_LEVEL_DUSTBIN;
    public static int PERMISSION_LEVEL_POUR;
    public static int PERMISSION_LEVEL_CLEAN;
    public static boolean SEND_CHAT_MESSAGE_TO_NORMAL_PLAYERS;

    private Config() {}

    public static void synchronizeConfiguration(File file) {
        Configuration config = new Configuration(file);
        config.load();

        ITEM_SWEEP_INTERVAL = config.getInt(
                "ITEM_SWEEP_INTERVAL", CATEGORY, 600, 0, 360000,
                "Auto sweeping interval in seconds. 0 disables automatic sweeping (the clean command still works).");
        ITEM_OVERLOAD_THRESHOLD = config.getInt(
                "ITEM_OVERLOAD_THRESHOLD", CATEGORY, 640, 0, Integer.MAX_VALUE,
                "If the number of swept items of one type in one chunk exceeds this value, notify operators.");
        OVERLOAD_MESSAGE = config.getString(
                "OVERLOAD_MESSAGE", CATEGORY,
                "[Sweeper Maid]: The number of dropped items in the region ($1, $2) is too large, with a total of $3 items!",
                "Overload warning. $1/$2 = chunk block X/Z, $3 = item count, $4 = item registry name (1.7.10 port extension).");
        extraEntityTypesSet = toSet(config.getStringList(
                "EXTRA_ENTITY_TYPES", CATEGORY,
                new String[] { "minecraft:arrow", "minecraft:spectral_arrow", "oceanworld:drip_ice" },
                "Extra non-item entity registry names removed by sweeping. For 1.7.10 use the modid:name form; legacy modid.name and unnamespaced vanilla names are also matched."));

        itemWhitelistSet = toSet(config.getStringList(
                "ITEM_WHITELIST", CATEGORY,
                new String[] { "minecraft:nether_star", "minecraft:heavy_core" },
                "Dropped items whose registry names are listed here are never swept."));
        itemBlacklistSet = toSet(config.getStringList(
                "ITEM_BLACKLIST", CATEGORY,
                new String[] { "minecraft:cobblestone", "minecraft:sand" },
                "Dropped items whose registry names are listed here are always removed and counted as blacklisted (takes priority over the whitelist)."));

        MESSAGE_AFTER_SWEEP = config.getString(
                "MESSAGE_AFTER_SWEEP", CATEGORY,
                "[Sweeper Maid]: $1 dropped items, $2 unnecessary entities and $3 blacklist items are cleaned during this sweeping.",
                "Action bar message after sweeping. $1 = swept item count, $2 = extra entity count, $3 = blacklist item count.");
        MESSAGE_BEFORE_SWEEP_15_30_60 = config.getString(
                "MESSAGE_BEFORE_SWEEP_15_30_60", CATEGORY,
                "[Sweeper Maid]: I'll sweep the floor in $1 seconds!",
                "Warning when 300, 600 or 1200 ticks remain. $1 = remaining seconds.");
        MESSAGE_BEFORE_SWEEP_1_10 = config.getString(
                "MESSAGE_BEFORE_SWEEP_1_10", CATEGORY,
                "[Sweeper Maid]: I'll sweep the floor in $1 seconds!",
                "Countdown when at most 10 seconds remain. $1 = remaining seconds.");
        MESSAGE_WRONG_DUSTBIN = config.getString(
                "MESSAGE_WRONG_DUSTBIN", CATEGORY,
                "[Sweeper Maid]: Wrong dustbin.",
                "Message when a dustbin index does not exist.");
        MESSAGE_SUCCESSFULLY_POUR = config.getString(
                "MESSAGE_SUCCESSFULLY_POUR", CATEGORY,
                "[Sweeper Maid]: Poured everything out of dustbin $1.",
                "Message after pouring a dustbin. $1 = dustbin index.");
        DUSTBIN_NAME = config.getString(
                "DUSTBIN_NAME", CATEGORY, "Dustbin ",
                "Prefix of every dustbin inventory title; the index is appended.");
        DUSTBIN_COUNT = config.getInt(
                "DUSTBIN_COUNT", CATEGORY, 8, 1, 256,
                "Number of dustbin inventories available to store swept items.");
        CHAT_MESSAGE_AFTER_SWEEP = config.getString(
                "CHAT_MESSAGE_AFTER_SWEEP", CATEGORY,
                "[Sweeper Maid]: Anything's missing? Let's checkout the dustbin:",
                "Header of the clickable chat message listing non-empty dustbins.");
        PERMISSION_LEVEL_DUSTBIN = config.getInt(
                "PERMISSION_LEVEL_DUSTBIN", CATEGORY, 0, 0, 4,
                "Permission level required for /sweepermaid dustbin [index].");
        PERMISSION_LEVEL_POUR = config.getInt(
                "PERMISSION_LEVEL_POUR", CATEGORY, 2, 0, 4,
                "Permission level required for /sweepermaid pour <index>.");
        PERMISSION_LEVEL_CLEAN = config.getInt(
                "PERMISSION_LEVEL_CLEAN", CATEGORY, 2, 0, 4,
                "Permission level required for /sweepermaid clean.");
        SEND_CHAT_MESSAGE_TO_NORMAL_PLAYERS = config.getBoolean(
                "SEND_CHAT_MESSAGE_TO_NORMAL_PLAYERS", CATEGORY, true,
                "If true, the chat message after sweeping (including clickable dustbin links) is sent to every player; otherwise only to operators.");

        if (config.hasChanged()) {
            config.save();
        }
    }

    private static Set<String> toSet(String[] values) {
        Set<String> result = new HashSet<String>();
        if (values != null) {
            for (String value : values) {
                if (value == null) {
                    continue;
                }
                String normalized = value.trim().toLowerCase(Locale.ROOT);
                if (normalized.length() > 0) {
                    result.add(normalized);
                }
            }
        }
        return result;
    }

    /**
     * Matches a raw registry/entity name against a normalized configuration set.
     * Accepts namespaced names, unnamespaced vanilla names, and the legacy
     * {@code modid.name} style returned by EntityList in 1.7.10.
     */
    public static boolean matchesKey(Set<String> configured, String raw) {
        if (configured == null || configured.isEmpty() || raw == null) {
            return false;
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (configured.contains(lower)) {
            return true;
        }
        if (lower.indexOf(':') < 0 && configured.contains("minecraft:" + lower)) {
            return true;
        }
        int dot = lower.indexOf('.');
        if (dot > 0) {
            String colonForm = lower.substring(0, dot) + ":" + lower.substring(dot + 1);
            if (configured.contains(colonForm)) {
                return true;
            }
        }
        return false;
    }
}
