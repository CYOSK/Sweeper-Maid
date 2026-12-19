package com.hexagram2021.sweeper_maid;

import com.hexagram2021.sweeper_maid.save.DustbinInventory;
import com.hexagram2021.sweeper_maid.save.SMSavedData;
import cpw.mods.fml.common.network.IGuiHandler;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.world.World;

public class GuiHandler implements IGuiHandler {

    @Override
    public Object getServerGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id != SweeperMaid.GUI_ID_DUSTBIN || !(player instanceof EntityPlayerMP)) {
            return null;
        }
        DustbinInventory dustbin = SMSavedData.getDustbinContainer(x);
        if (dustbin == null) {
            return null;
        }
        return new ContainerChest(player.inventory, dustbin);
    }

    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        return null;
    }
}
