package com.hexagram2021.sweeper_maid.save;

import com.hexagram2021.sweeper_maid.Config;
import java.util.Arrays;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/**
 * A 54-slot dustbin inventory. The same class is used as a throw-away client
 * placeholder and as the real persisted inventory on the logical server.
 */
public class DustbinInventory implements IInventory {

    public static final int SIZE = 54;

    private final ItemStack[] slots = new ItemStack[SIZE];
    private final int index;
    private final SMSavedData data;

    public DustbinInventory(int index, SMSavedData data) {
        this.index = index;
        this.data = data;
    }

    public int getIndex() {
        return index;
    }

    @Override
    public int getSizeInventory() {
        return SIZE;
    }

    @Override
    public ItemStack getStackInSlot(int slotIn) {
        if (slotIn < 0 || slotIn >= slots.length) {
            return null;
        }
        return slots[slotIn];
    }

    @Override
    public ItemStack decrStackSize(int index, int count) {
        if (index < 0 || index >= slots.length || slots[index] == null) {
            return null;
        }
        ItemStack stack = slots[index];
        ItemStack result;
        if (stack.stackSize <= count) {
            result = stack;
            slots[index] = null;
        } else {
            result = stack.splitStack(count);
            if (stack.stackSize <= 0) {
                slots[index] = null;
            }
        }
        markDirty();
        return result;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int index) {
        if (index < 0 || index >= slots.length) {
            return null;
        }
        ItemStack stack = slots[index];
        slots[index] = null;
        return stack;
    }

    @Override
    public void setInventorySlotContents(int index, ItemStack stack) {
        if (index < 0 || index >= slots.length) {
            return;
        }
        slots[index] = stack;
        if (stack != null && stack.stackSize > getInventoryStackLimit()) {
            stack.stackSize = getInventoryStackLimit();
        }
        markDirty();
    }

    @Override
    public String getInventoryName() {
        return Config.DUSTBIN_NAME + index;
    }

    @Override
    public boolean hasCustomInventoryName() {
        return true;
    }

    @Override
    public int getInventoryStackLimit() {
        return 64;
    }

    @Override
    public void markDirty() {
        if (data != null) {
            data.markDirty();
        }
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return true;
    }

    @Override
    public void openInventory() {}

    @Override
    public void closeInventory() {}

    @Override
    public boolean isItemValidForSlot(int index, ItemStack stack) {
        return true;
    }

    public void clearContent() {
        Arrays.fill(slots, null);
        markDirty();
    }

    public boolean isEmpty() {
        for (ItemStack stack : slots) {
            if (stack != null && stack.stackSize > 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSameItem(ItemStack first, ItemStack second) {
        if (first == null || second == null) {
            return false;
        }
        return first.getItem() == second.getItem()
                && first.isItemEqual(second)
                && ItemStack.areItemStackTagsEqual(first, second);
    }

    private int stackLimitFor(ItemStack stack) {
        return Math.min(getInventoryStackLimit(), stack.getMaxStackSize());
    }

    /**
     * Returns true if the complete stack fits in this dustbin. Mirrors
     * SimpleContainer#canAddItem on 1.20: fill matching existing stacks first,
     * then use the first empty slot once.
     */
    public boolean canAddItem(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) {
            return false;
        }
        ItemStack probe = stack.copy();
        boolean emptySlotUsed = false;
        for (int i = 0; i < slots.length; ++i) {
            if (probe.stackSize <= 0) {
                return true;
            }
            ItemStack existing = slots[i];
            if (existing == null) {
                if (!emptySlotUsed) {
                    emptySlotUsed = true;
                    int move = Math.min(stackLimitFor(probe), probe.stackSize);
                    probe.stackSize -= move;
                }
            } else if (isSameItem(existing, probe)) {
                int space = stackLimitFor(existing) - existing.stackSize;
                if (space > 0) {
                    probe.stackSize -= Math.min(space, probe.stackSize);
                }
            }
        }
        return probe.stackSize <= 0;
    }

    /**
     * Adds a copy of the given stack. Returns the leftover stack (or null when
     * everything fitted), matching SimpleContainer#addItem semantics.
     */
    public ItemStack addItem(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) {
            return stack;
        }
        ItemStack remaining = stack.copy();
        boolean changed = false;

        for (int i = 0; i < slots.length && remaining.stackSize > 0; ++i) {
            ItemStack existing = slots[i];
            if (existing != null && isSameItem(existing, remaining)) {
                int space = stackLimitFor(existing) - existing.stackSize;
                if (space > 0) {
                    int move = Math.min(space, remaining.stackSize);
                    existing.stackSize += move;
                    remaining.stackSize -= move;
                    changed = true;
                }
            }
        }

        for (int i = 0; i < slots.length && remaining.stackSize > 0; ++i) {
            if (slots[i] == null) {
                int move = Math.min(stackLimitFor(remaining), remaining.stackSize);
                ItemStack placed = remaining.copy();
                placed.stackSize = move;
                slots[i] = placed;
                remaining.stackSize -= move;
                changed = true;
            }
        }

        if (changed) {
            markDirty();
        }
        return remaining.stackSize <= 0 ? null : remaining;
    }

    public NBTTagList writeItems() {
        NBTTagList list = new NBTTagList();
        for (ItemStack stack : slots) {
            if (stack != null && stack.stackSize > 0) {
                NBTTagCompound compound = new NBTTagCompound();
                stack.writeToNBT(compound);
                list.appendTag(compound);
            }
        }
        return list;
    }

    public void readItems(NBTTagList list) {
        Arrays.fill(slots, null);
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.tagCount() && i < slots.length; ++i) {
            try {
                ItemStack stack = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i));
                if (stack != null) {
                    slots[i] = stack;
                }
            } catch (RuntimeException e) {
                // Ignore a single broken stack so that one bad entry cannot wipe
                // the remaining dustbin contents.
            }
        }
    }
}
