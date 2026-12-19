package com.hexagram2021.sweeper_maid.save;

import com.hexagram2021.sweeper_maid.Config;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;

/**
 * Per-world saved data holding all dustbins. The NBT layout is compatible with
 * the original mod: { Dustbins: [ { Items: [ ... ] }, ... ] }, including legacy
 * root-level { Items: [ ... ] } data, which is loaded as an additional dustbin.
 */
public class SMSavedData extends WorldSavedData {

    public static final String SAVED_DATA_NAME = "SweeperMaid-SavedData";
    private static final String TAG_ITEMS = "Items";
    private static final String TAG_DUSTBINS = "Dustbins";

    private static SMSavedData INSTANCE;

    public final List<DustbinInventory> dustbins = new ArrayList<DustbinInventory>();

    public SMSavedData(String name) {
        super(name);
    }

    public SMSavedData() {
        super(SAVED_DATA_NAME);
    }

    public static SMSavedData getInstance() {
        return INSTANCE;
    }

    public static void clearInstance() {
        INSTANCE = null;
    }

    public static void initForServer(MinecraftServer server) {
        World world = server.worldServerForDimension(0);
        if (world == null) {
            INSTANCE = null;
            return;
        }
        MapStorage storage = world.mapStorage;
        SMSavedData data = (SMSavedData) storage.loadData(SMSavedData.class, SAVED_DATA_NAME);
        if (data == null) {
            data = new SMSavedData(SAVED_DATA_NAME);
            storage.setData(SAVED_DATA_NAME, data);
        }
        INSTANCE = data;
        data.initializeInstance();
    }

    @Override
    public void readFromNBT(NBTTagCompound compound) {
        dustbins.clear();
        if (compound.hasKey(TAG_DUSTBINS, 9)) {
            NBTTagList list = compound.getTagList(TAG_DUSTBINS, 10);
            for (int i = 0; i < list.tagCount(); ++i) {
                NBTTagCompound dustbinTag = list.getCompoundTagAt(i);
                DustbinInventory dustbin = new DustbinInventory(dustbins.size(), this);
                dustbin.readItems(dustbinTag.getTagList(TAG_ITEMS, 10));
                dustbins.add(dustbin);
            }
        }
        if (compound.hasKey(TAG_ITEMS, 9)) {
            DustbinInventory legacy = new DustbinInventory(dustbins.size(), this);
            legacy.readItems(compound.getTagList(TAG_ITEMS, 10));
            dustbins.add(legacy);
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound compound) {
        NBTTagList list = new NBTTagList();
        for (DustbinInventory dustbin : dustbins) {
            NBTTagCompound dustbinTag = new NBTTagCompound();
            dustbinTag.setTag(TAG_ITEMS, dustbin.writeItems());
            list.appendTag(dustbinTag);
        }
        compound.setTag(TAG_DUSTBINS, list);
    }

    /**
     * Atomically adds the whole dropped stack to the first dustbin that can
     * hold all of it; if no dustbin can, the items are simply discarded (the
     * dropped entity is removed either way, as in the original mod).
     */
    public void addItemToDustbin(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) {
            return;
        }
        for (DustbinInventory dustbin : dustbins) {
            if (dustbin.canAddItem(stack)) {
                dustbin.addItem(stack);
                return;
            }
        }
    }

    public static DustbinInventory getDustbinContainer(int index) {
        SMSavedData data = INSTANCE;
        if (data == null) {
            return null;
        }
        return data.getDustbin(index);
    }

    public DustbinInventory getDustbin(int index) {
        if (index < 0 || index >= dustbins.size()) {
            return null;
        }
        return dustbins.get(index);
    }

    public int getDustbinCount() {
        return dustbins.size();
    }

    private void initializeInstance() {
        int expected = Math.max(Config.DUSTBIN_COUNT, 0);
        if (dustbins.size() == expected) {
            return;
        }
        if (dustbins.size() < expected) {
            for (int i = dustbins.size(); i < expected; ++i) {
                dustbins.add(new DustbinInventory(i, this));
            }
        } else {
            while (dustbins.size() > expected) {
                dustbins.remove(dustbins.size() - 1);
            }
        }
        markDirty();
    }
}
