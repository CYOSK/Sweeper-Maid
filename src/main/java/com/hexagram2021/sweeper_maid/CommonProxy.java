package com.hexagram2021.sweeper_maid;

import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.network.IGuiHandler;
import cpw.mods.fml.common.network.NetworkRegistry;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        Config.synchronizeConfiguration(event.getSuggestedConfigurationFile());
        SweeperMaid.LOG.info(
                "Sweeper Maid config loaded: interval={}s, dustbins={}, permission(dustbin/pour/clean)={}/{}/{}",
                Integer.valueOf(Config.ITEM_SWEEP_INTERVAL),
                Integer.valueOf(Config.DUSTBIN_COUNT),
                Integer.valueOf(Config.PERMISSION_LEVEL_DUSTBIN),
                Integer.valueOf(Config.PERMISSION_LEVEL_POUR),
                Integer.valueOf(Config.PERMISSION_LEVEL_CLEAN));
    }

    public void init(FMLInitializationEvent event) {
        NetworkRegistry.INSTANCE.registerGuiHandler(SweeperMaid.instance, getGuiHandler());
    }

    protected IGuiHandler getGuiHandler() {
        return new GuiHandler();
    }
}
