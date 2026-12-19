package com.hexagram2021.sweeper_maid.client;

import com.hexagram2021.sweeper_maid.GuiHandler;
import com.hexagram2021.sweeper_maid.SweeperMaid;
import com.hexagram2021.sweeper_maid.save.DustbinInventory;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

public class ClientGuiHandler extends GuiHandler {

    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id != SweeperMaid.GUI_ID_DUSTBIN) {
            return null;
        }
        // Placeholder inventory: vanilla's S30PacketWindowItems fills the slots
        // after the container is opened, exactly like a vanilla large chest.
        return new GuiChest(player.inventory, new DustbinInventory(x, null));
    }
}
