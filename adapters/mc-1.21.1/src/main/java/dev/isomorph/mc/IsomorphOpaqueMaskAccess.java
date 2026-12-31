package dev.isomorph.mc;

public interface IsomorphOpaqueMaskAccess {
    byte STATE_DIRTY = 0;
    byte STATE_EMPTY = 1;
    byte STATE_MIXED = 2;
    byte STATE_FULL = 3;

    boolean isomorph$isOpaqueMaskReady();

    byte isomorph$ensureOpaqueMask();

    long[] isomorph$opaqueMask();

    void isomorph$invalidateOpaqueMask();

    int isomorph$fullFaceMask();
}
