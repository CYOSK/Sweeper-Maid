package com.hexagram2021.sweeper_maid.client;

import com.hexagram2021.sweeper_maid.CommonProxy;
import cpw.mods.fml.common.network.IGuiHandler;

public class ClientProxy extends CommonProxy {

    @Override
    protected IGuiHandler getGuiHandler() {
        return new ClientGuiHandler();
    }
}
