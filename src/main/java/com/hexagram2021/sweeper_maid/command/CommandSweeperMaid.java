package com.hexagram2021.sweeper_maid.command;

import com.hexagram2021.sweeper_maid.Config;
import com.hexagram2021.sweeper_maid.SweeperMaid;
import com.hexagram2021.sweeper_maid.save.DustbinInventory;
import com.hexagram2021.sweeper_maid.save.SMSavedData;
import cpw.mods.fml.common.FMLCommonHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

public class CommandSweeperMaid extends CommandBase {

    @Override
    public String getCommandName() {
        return "sweepermaid";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/sweepermaid <dustbin [index]|open <index>|pour <index>|clean>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args == null || args.length == 0) {
            send(sender, getCommandUsage(sender), EnumChatFormatting.YELLOW);
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("dustbin".equals(sub)) {
            handleDustbin(sender, args, false);
            return;
        }
        if ("open".equals(sub)) {
            handleDustbin(sender, args, true);
            return;
        }
        if ("pour".equals(sub)) {
            handlePour(sender, args);
            return;
        }
        if ("clean".equals(sub)) {
            handleClean(sender);
            return;
        }
        send(sender, getCommandUsage(sender), EnumChatFormatting.RED);
    }

    private void handleDustbin(ICommandSender sender, String[] args, boolean requireIndex) {
        int required = requireIndex ? 0 : Config.PERMISSION_LEVEL_DUSTBIN;
        if (!hasPermission(sender, required)) {
            sendNoPermission(sender);
            return;
        }
        if (!(sender instanceof EntityPlayerMP)) {
            // The original mod only opens a dustbin for an actual player and
            // silently ignores console/command-block senders.
            return;
        }
        if (requireIndex && args.length < 2) {
            send(sender, getCommandUsage(sender), EnumChatFormatting.YELLOW);
            return;
        }
        int index = 0;
        if (args.length >= 2) {
            Integer parsed = parseIndex(args[1]);
            if (parsed == null) {
                send(sender, "Invalid dustbin index: " + args[1], EnumChatFormatting.RED);
                return;
            }
            index = parsed.intValue();
        }
        DustbinInventory dustbin = SMSavedData.getDustbinContainer(index);
        if (dustbin == null) {
            send(sender, Config.MESSAGE_WRONG_DUSTBIN, EnumChatFormatting.WHITE);
            return;
        }
        EntityPlayerMP player = (EntityPlayerMP) sender;
        player.openGui(SweeperMaid.instance, SweeperMaid.GUI_ID_DUSTBIN, player.worldObj, index, 0, 0);
    }

    private void handlePour(ICommandSender sender, String[] args) {
        if (!hasPermission(sender, Config.PERMISSION_LEVEL_POUR)) {
            sendNoPermission(sender);
            return;
        }
        if (args.length < 2) {
            send(sender, getCommandUsage(sender), EnumChatFormatting.YELLOW);
            return;
        }
        Integer parsed = parseIndex(args[1]);
        if (parsed == null) {
            send(sender, "Invalid dustbin index: " + args[1], EnumChatFormatting.RED);
            return;
        }
        int index = parsed.intValue();
        DustbinInventory dustbin = SMSavedData.getDustbinContainer(index);
        if (dustbin == null) {
            send(sender, Config.MESSAGE_WRONG_DUSTBIN, EnumChatFormatting.RED);
            return;
        }
        dustbin.clearContent();
        String text = SweeperMaid.format(Config.MESSAGE_SUCCESSFULLY_POUR, Integer.valueOf(index));
        send(sender, text, EnumChatFormatting.WHITE);
        broadcastToAdminsExcept(sender, text);
    }

    private void handleClean(ICommandSender sender) {
        if (!hasPermission(sender, Config.PERMISSION_LEVEL_CLEAN)) {
            sendNoPermission(sender);
            return;
        }
        SweeperMaid.clean.run();
    }

    private boolean hasPermission(ICommandSender sender, int level) {
        if (level <= 0) {
            return true;
        }
        if (sender instanceof MinecraftServer) {
            return true;
        }
        return sender.canCommandSenderUseCommand(level, "sweepermaid");
    }

    private static Integer parseIndex(String value) {
        try {
            return Integer.valueOf(Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void send(ICommandSender sender, String text, EnumChatFormatting color) {
        ChatComponentText component = new ChatComponentText(text == null ? "" : text);
        if (color != null) {
            component.getChatStyle().setColor(color);
        }
        sender.addChatMessage(component);
    }

    private static void sendNoPermission(ICommandSender sender) {
        send(sender, StatCollector.translateToLocal("commands.generic.permission"), EnumChatFormatting.RED);
    }

    private static void broadcastToAdminsExcept(ICommandSender sender, String text) {
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return;
        }
        World world = server.worldServerForDimension(0);
        if (world != null && !world.getGameRules().getGameRuleBooleanValue("sendCommandFeedback")) {
            return;
        }
        List<EntityPlayerMP> players = new ArrayList<EntityPlayerMP>(
                server.getConfigurationManager().playerEntityList);
        for (EntityPlayerMP player : players) {
            if (player == sender) {
                continue;
            }
            if (server.getConfigurationManager().func_152596_g(player.getGameProfile())) {
                ChatComponentText component = new ChatComponentText(text == null ? "" : text);
                player.addChatMessage(component);
            }
        }
    }

    @Override
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args == null || args.length == 0) {
            return null;
        }
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, new String[] { "clean", "dustbin", "open", "pour" });
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("dustbin".equals(sub) || "open".equals(sub) || "pour".equals(sub)) {
                int count = Math.max(Config.DUSTBIN_COUNT, 0);
                String[] indexes = new String[count];
                for (int i = 0; i < count; ++i) {
                    indexes[i] = Integer.toString(i);
                }
                return getListOfStringsMatchingLastWord(args, indexes);
            }
        }
        return null;
    }
}
