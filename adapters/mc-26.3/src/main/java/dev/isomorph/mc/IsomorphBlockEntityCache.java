package dev.isomorph.mc;

import dev.isomorph.core.visibility.StaticBlockEntityCache;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BannerRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.HangingSignRenderer;
import net.minecraft.client.renderer.blockentity.ShulkerBoxRenderer;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import net.minecraft.client.renderer.blockentity.StandingSignRenderer;
import net.minecraft.client.renderer.blockentity.state.BannerRenderState;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class IsomorphBlockEntityCache {
    private static final double SIGN_OUTLINE_DIST_SQ = 16.0 * 16.0;
    private static final StaticBlockEntityCache CACHE = new StaticBlockEntityCache(2048);
    private static final int[] HANDLE_SCRATCH = new int[1];

    private static BlockEntityRenderState[] states = new BlockEntityRenderState[1024];
    private static int nextHandle;
    private static int frameId;
    private static int lightEpoch = 1;
    private static int minSx = Integer.MAX_VALUE, maxSx = Integer.MIN_VALUE;
    private static int minSy = Integer.MAX_VALUE, maxSy = Integer.MIN_VALUE;
    private static int minSz = Integer.MAX_VALUE, maxSz = Integer.MIN_VALUE;
    private static long hitCount;
    private static long missCount;

    private IsomorphBlockEntityCache() {}

    public static void beginFrame() {
        frameId++;
        CACHE.beginFrame();
    }

    public static void invalidate() {
        CACHE.clear();
        Arrays.fill(states, 0, nextHandle, null);
        nextHandle = 0;
        lightEpoch++;
        minSx = Integer.MAX_VALUE; maxSx = Integer.MIN_VALUE;
        minSy = Integer.MAX_VALUE; maxSy = Integer.MIN_VALUE;
        minSz = Integer.MAX_VALUE; maxSz = Integer.MIN_VALUE;
    }

    public static void invalidateSection(int sx, int sy, int sz) {
        if (nextHandle == 0) return;
        CACHE.invalidateSectionAndNeighbors(sx, sy, sz);
    }

    public static boolean isCacheable(
            BlockEntity be, BlockEntityRenderer<?, ?> renderer, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        if (!IsomorphClient.enabled || !IsomorphModules.ENTITIES || be == null || renderer == null || crumbling != null) {
            return false;
        }
        Class<?> cls = renderer.getClass();
        if (cls == ChestRenderer.class) {
            return be instanceof LidBlockEntity lid
                    && lid.getOpenNess(0.0f) == 0.0f && lid.getOpenNess(1.0f) == 0.0f;
        }
        if (cls == StandingSignRenderer.class || cls == HangingSignRenderer.class) {
            return be instanceof SignBlockEntity;
        }
        if (cls == BannerRenderer.class) {
            return be instanceof BannerBlockEntity;
        }
        if (cls == ShulkerBoxRenderer.class) {
            return be instanceof ShulkerBoxBlockEntity shulker
                    && shulker.getProgress(0.0f) == 0.0f && shulker.getProgress(1.0f) == 0.0f;
        }
        if (cls == SkullBlockRenderer.class) {
            if (!(be instanceof SkullBlockEntity skull)
                    || skull.getAnimation(0.0f) != 0.0f || skull.getAnimation(1.0f) != 0.0f) {
                return false;
            }
            BlockState bs = be.getBlockState();
            if (!(bs.getBlock() instanceof AbstractSkullBlock skullBlock)) {
                return false;
            }
            return skullBlock.getType() != SkullBlock.Types.PLAYER || skull.getOwnerProfile() == null;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public static <E extends BlockEntity, S extends BlockEntityRenderState> S getOrExtract(
            E be, BlockEntityRenderer<E, S> renderer, float partialTick, Vec3 cameraPos) {
        BlockPos pos = be.getBlockPos();
        long posKey = pos.asLong();
        BlockState state = be.getBlockState();
        long sig = ((long) System.identityHashCode(be) << 32)
                | (System.identityHashCode(state) & 0xFFFFFFFFL);
        int anim = 0;

        Class<?> cls = renderer.getClass();
        boolean isBanner = cls == BannerRenderer.class;
        if (cls == StandingSignRenderer.class || cls == HangingSignRenderer.class) {
            SignBlockEntity sign = (SignBlockEntity) be;
            long textSig = ((long) System.identityHashCode(sign.getText(SignTextSlot.FRONT)) << 32)
                    | (System.identityHashCode(sign.getText(SignTextSlot.BACK)) & 0xFFFFFFFFL);
            sig ^= Long.rotateLeft(textSig, 17);
            sig ^= ((long) sign.getMaxTextLineWidth() << 8) ^ sign.getTextLineHeight();
            anim = (Minecraft.getInstance().isTextFilteringEnabled() ? 2 : 0)
                    | (isSignOutlineVisible(pos) ? 1 : 0);
        } else if (isBanner) {
            BannerBlockEntity banner = (BannerBlockEntity) be;
            sig ^= Long.rotateLeft(System.identityHashCode(banner.getPatterns()), 21)
                    ^ ((long) banner.getBaseColor().ordinal() << 4);
        } else if (cls == ShulkerBoxRenderer.class) {
            DyeColor c = ((ShulkerBoxBlockEntity) be).getColor();
            sig ^= ((long) (c != null ? c.ordinal() + 1 : 0)) << 5;
        }

        byte kindId = StaticBlockEntityCache.KIND_CHEST;
        if (cls == StandingSignRenderer.class) kindId = StaticBlockEntityCache.KIND_SIGN;
        else if (cls == HangingSignRenderer.class) kindId = StaticBlockEntityCache.KIND_HANGING_SIGN;
        else if (isBanner) kindId = StaticBlockEntityCache.KIND_BANNER;
        else if (cls == ShulkerBoxRenderer.class) kindId = StaticBlockEntityCache.KIND_SHULKER;
        else if (cls == SkullBlockRenderer.class) kindId = StaticBlockEntityCache.KIND_SKULL;

        int sx = pos.getX() >> 4, sy = pos.getY() >> 4, sz = pos.getZ() >> 4;
        int res = CACHE.checkOrUpdate(posKey, sx, sy, sz, kindId, sig, lightEpoch, anim, frameId, HANDLE_SCRATCH);
        int handle = HANDLE_SCRATCH[0];
        if (res == StaticBlockEntityCache.RESULT_REUSE && handle >= 0 && handle < nextHandle) {
            BlockEntityRenderState cached = states[handle];
            if (cached != null) {
                if (isBanner && cached instanceof BannerRenderState bannerState) {
                    Level level = be.getLevel();
                    long gameTime = level != null ? level.getGameTime() : 0L;
                    long seed = (long) (pos.getX() * 7 + pos.getY() * 9 + pos.getZ() * 13) + gameTime;
                    bannerState.phase = ((float) Math.floorMod(seed, 100L) + partialTick) / 100.0f;
                }
                hitCount++;
                return (S) cached;
            }
        }

        missCount++;
        S fresh = renderer.createRenderState();
        renderer.extractRenderState(be, fresh, partialTick, cameraPos, null);

        if (handle < 0 || handle >= nextHandle) {
            handle = allocateHandle();
            CACHE.commitHandle(posKey, handle);
        }
        states[handle] = fresh;
        return fresh;
    }

    private static boolean isSignOutlineVisible(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != null && mc.options.getCameraType().isFirstPerson() && player.isScoping()) {
            return true;
        }
        Entity cam = mc.getCameraEntity();
        if (cam == null) return false;
        double dx = cam.getX() - (pos.getX() + 0.5);
        double dy = cam.getY() - (pos.getY() + 0.5);
        double dz = cam.getZ() - (pos.getZ() + 0.5);
        return (dx * dx + dy * dy + dz * dz) < SIGN_OUTLINE_DIST_SQ;
    }

    private static int allocateHandle() {
        int h = nextHandle++;
        if (h >= states.length) {
            if (states.length >= 16384) {
                invalidate();
                return nextHandle++;
            }
            states = Arrays.copyOf(states, states.length << 1);
        }
        return h;
    }

    public static long hits() { return hitCount; }
    public static long misses() { return missCount; }

    public static void resetStats() {
        hitCount = 0;
        missCount = 0;
    }
}
