package com.hexagram2021.sweeper_maid;

import com.hexagram2021.sweeper_maid.command.CommandSweeperMaid;
import com.hexagram2021.sweeper_maid.save.DustbinInventory;
import com.hexagram2021.sweeper_maid.save.SMSavedData;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.MathHelper;
import net.minecraft.event.ClickEvent;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(
        modid = SweeperMaid.MODID,
        name = SweeperMaid.MODNAME,
        version = Tags.VERSION,
        acceptedMinecraftVersions = "[1.7.10]",
        acceptableRemoteVersions = "*")
public class SweeperMaid {

    public static final String MODID = "sweeper_maid";
    public static final String MODNAME = "Sweeper Maid";
    public static final Logger LOG = LogManager.getLogger(MODID);
    public static final int GUI_ID_DUSTBIN = 0;

    @SidedProxy(
            clientSide = "com.hexagram2021.sweeper_maid.client.ClientProxy",
            serverSide = "com.hexagram2021.sweeper_maid.CommonProxy")
    public static CommonProxy proxy;

    public static SweeperMaid instance;

    private static boolean toSweep = false;
    private static int sweepTickRemain = 0;
    public static Runnable clean = new Runnable() {
        @Override
        public void run() {}
    };

    public SweeperMaid() {
        instance = this;
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
        // TickEvent lives on FML's event bus in 1.7.10 (not the Forge bus).
        FMLCommonHandler.instance().bus().register(this);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        final MinecraftServer server = event.getServer();
        SMSavedData.initForServer(server);
        sweepTickRemain = Config.ITEM_SWEEP_INTERVAL * 20;
        toSweep = false;
        clean = new Runnable() {
            @Override
            public void run() {
                toSweep = true;
                sweepTickRemain = Config.ITEM_SWEEP_INTERVAL * 20;
            }
        };
        event.registerServerCommand(new CommandSweeperMaid());
        LOG.info(
                "Sweeper Maid 1.7.10 enabled. Sweep interval: {}s, dustbins: {}, config loaded.",
                Integer.valueOf(Config.ITEM_SWEEP_INTERVAL),
                Integer.valueOf(Config.DUSTBIN_COUNT));
    }

    @Mod.EventHandler
    public void serverStopped(FMLServerStoppedEvent event) {
        toSweep = false;
        sweepTickRemain = 0;
        SMSavedData.clearInstance();
        clean = new Runnable() {
            @Override
            public void run() {}
        };
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            if (toSweep) {
                toSweep = false;
                MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
                if (server != null && SMSavedData.getInstance() != null) {
                    doSweeping(server);
                }
            }
            return;
        }

        if (Config.ITEM_SWEEP_INTERVAL <= 0) {
            return;
        }
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return;
        }

        --sweepTickRemain;
        if (sweepTickRemain <= 0) {
            toSweep = true;
            sweepTickRemain = Config.ITEM_SWEEP_INTERVAL * 20;
        } else if (sweepTickRemain == 300 || sweepTickRemain == 600 || sweepTickRemain == 1200) {
            sendActionBarAll(
                    server,
                    format(Config.MESSAGE_BEFORE_SWEEP_15_30_60, Integer.valueOf(sweepTickRemain / 20)),
                    EnumChatFormatting.GRAY);
        } else if (sweepTickRemain % 20 == 0 && sweepTickRemain / 20 <= 10) {
            sendActionBarAll(
                    server,
                    format(Config.MESSAGE_BEFORE_SWEEP_1_10, Integer.valueOf(sweepTickRemain / 20)),
                    EnumChatFormatting.GOLD);
        }
    }

    private static void doSweeping(MinecraftServer server) {
        SMSavedData savedData = SMSavedData.getInstance();
        if (savedData == null) {
            return;
        }

        int droppedItems = 0;
        int extraEntities = 0;
        int blacklistedItems = 0;
        Map<String, ChunkItemCounts> chunkItemCounts = new LinkedHashMap<String, ChunkItemCounts>();

        for (WorldServer world : server.worldServers) {
            if (world == null || world.isRemote) {
                continue;
            }
            List<Entity> snapshot = new ArrayList<Entity>(world.loadedEntityList);
            List<Entity> toRemove = new ArrayList<Entity>();
            for (Entity entity : snapshot) {
                if (entity == null || entity.isDead) {
                    continue;
                }
                if (entity instanceof EntityItem) {
                    EntityItem entityItem = (EntityItem) entity;
                    ItemStack stack = entityItem.getEntityItem();
                    if (stack == null || stack.stackSize <= 0 || stack.getItem() == null) {
                        continue;
                    }
                    String itemName = Item.itemRegistry.getNameForObject(stack.getItem());
                    if (itemName == null) {
                        continue;
                    }
                    if (Config.matchesKey(Config.itemBlacklistSet, itemName)) {
                        blacklistedItems += stack.stackSize;
                        toRemove.add(entity);
                        continue;
                    }
                    if (Config.matchesKey(Config.itemWhitelistSet, itemName)) {
                        continue;
                    }

                    savedData.addItemToDustbin(stack);
                    droppedItems += stack.stackSize;
                    toRemove.add(entity);

                    int chunkX = MathHelper.floor_double(entity.posX) >> 4;
                    int chunkZ = MathHelper.floor_double(entity.posZ) >> 4;
                    String chunkKey = world.provider.dimensionId + ":" + chunkX + ":" + chunkZ;
                    ChunkItemCounts counts = chunkItemCounts.get(chunkKey);
                    if (counts == null) {
                        counts = new ChunkItemCounts(chunkX * 16, chunkZ * 16);
                        chunkItemCounts.put(chunkKey, counts);
                    }
                    Integer previous = counts.items.get(itemName);
                    counts.items.put(
                            itemName,
                            Integer.valueOf((previous == null ? 0 : previous.intValue()) + stack.stackSize));
                } else {
                    String entityName = getEntityString(entity);
                    if (entityName != null && Config.matchesKey(Config.extraEntityTypesSet, entityName)) {
                        ++extraEntities;
                        toRemove.add(entity);
                    }
                }
            }
            for (Entity entity : toRemove) {
                entity.setDead();
            }
        }

        sendActionBarAll(
                server,
                format(
                        Config.MESSAGE_AFTER_SWEEP,
                        Integer.valueOf(droppedItems),
                        Integer.valueOf(extraEntities),
                        Integer.valueOf(blacklistedItems)),
                EnumChatFormatting.AQUA);

        List<EntityPlayerMP> players = new ArrayList<EntityPlayerMP>(
                server.getConfigurationManager().playerEntityList);
        for (EntityPlayerMP player : players) {
            boolean isOp = server.getConfigurationManager().func_152596_g(player.getGameProfile());
            if (Config.SEND_CHAT_MESSAGE_TO_NORMAL_PLAYERS || isOp) {
                player.addChatMessage(buildAfterSweepMessage(savedData));
            }
        }

        for (ChunkItemCounts counts : chunkItemCounts.values()) {
            for (Map.Entry<String, Integer> entry : counts.items.entrySet()) {
                int count = entry.getValue().intValue();
                if (count > Config.ITEM_OVERLOAD_THRESHOLD) {
                    String message = format(
                            Config.OVERLOAD_MESSAGE,
                            Integer.valueOf(counts.blockX),
                            Integer.valueOf(counts.blockZ),
                            Integer.valueOf(count),
                            entry.getKey());
                    broadcastToAdmins(server, message, EnumChatFormatting.BLUE);
                }
            }
        }
        savedData.markDirty();
    }

    private static String getEntityString(Entity entity) {
        try {
            return EntityList.getEntityString(entity);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static IChatComponent buildAfterSweepMessage(SMSavedData savedData) {
        ChatComponentText root = new ChatComponentText(Config.CHAT_MESSAGE_AFTER_SWEEP);
        boolean firstLink = true;
        int count = savedData.getDustbinCount();
        for (int i = 0; i < count; ++i) {
            DustbinInventory dustbin = savedData.getDustbin(i);
            if (dustbin == null || dustbin.isEmpty()) {
                continue;
            }
            if (firstLink) {
                root.appendSibling(new ChatComponentText(" "));
                firstLink = false;
            } else {
                root.appendSibling(new ChatComponentText(", "));
            }
            ChatComponentText link = new ChatComponentText("[" + Config.DUSTBIN_NAME + i + "]");
            link.getChatStyle().setColor(EnumChatFormatting.GREEN);
            link.getChatStyle().setChatClickEvent(new ClickEvent(
                    ClickEvent.Action.SUGGEST_COMMAND, "/sweepermaid dustbin " + i));
            root.appendSibling(link);
        }
        return root;
    }

    private static void sendActionBarAll(MinecraftServer server, String text, EnumChatFormatting color) {
        List<EntityPlayerMP> players = new ArrayList<EntityPlayerMP>(
                server.getConfigurationManager().playerEntityList);
        for (EntityPlayerMP player : players) {
            ChatComponentText component = new ChatComponentText(text);
            component.getChatStyle().setColor(color);
            player.playerNetServerHandler.sendPacket(new S02PacketChat(component, true));
        }
    }

    private static void broadcastToAdmins(MinecraftServer server, String text, EnumChatFormatting color) {
        World world = server.worldServerForDimension(0);
        if (world != null && !world.getGameRules().getGameRuleBooleanValue("sendCommandFeedback")) {
            return;
        }
        List<EntityPlayerMP> players = new ArrayList<EntityPlayerMP>(
                server.getConfigurationManager().playerEntityList);
        for (EntityPlayerMP player : players) {
            if (server.getConfigurationManager().func_152596_g(player.getGameProfile())) {
                ChatComponentText component = new ChatComponentText(text);
                component.getChatStyle().setColor(color);
                player.addChatMessage(component);
            }
        }
    }

    /**
     * Replaces $1..$n in the given template. Replaces from the highest index
     * downwards so $1 never corrupts $10.
     */
    public static String format(String template, Object... args) {
        String result = template == null ? "" : template;
        if (args != null) {
            for (int i = args.length; i >= 1; --i) {
                result = result.replace("$" + i, String.valueOf(args[i - 1]));
            }
        }
        return result;
    }

    private static final class ChunkItemCounts {
        final int blockX;
        final int blockZ;
        final Map<String, Integer> items = new LinkedHashMap<String, Integer>();

        ChunkItemCounts(int blockX, int blockZ) {
            this.blockX = blockX;
            this.blockZ = blockZ;
        }
    }
}
