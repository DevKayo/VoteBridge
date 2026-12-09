package dev.devkayo.votebridge.common.menu;

/** One filled slot of an opened menu. */
public record MenuSlot(int slot, ItemLook look, MenuAction action) {
}
