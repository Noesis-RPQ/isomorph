package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.ArmorStandRenderer;
import net.minecraft.client.renderer.entity.CaveSpiderRenderer;
import net.minecraft.client.renderer.entity.ChickenRenderer;
import net.minecraft.client.renderer.entity.CowRenderer;
import net.minecraft.client.renderer.entity.CreeperRenderer;
import net.minecraft.client.renderer.entity.DrownedRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.HuskRenderer;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.PigRenderer;
import net.minecraft.client.renderer.entity.SheepRenderer;
import net.minecraft.client.renderer.entity.SkeletonRenderer;
import net.minecraft.client.renderer.entity.SlimeRenderer;
import net.minecraft.client.renderer.entity.SpiderRenderer;
import net.minecraft.client.renderer.entity.SquidRenderer;
import net.minecraft.client.renderer.entity.StrayRenderer;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.client.renderer.entity.WitherSkeletonRenderer;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.ArmorStandRenderState;
import net.minecraft.client.renderer.entity.state.ChickenRenderState;
import net.minecraft.client.renderer.entity.state.CowRenderState;
import net.minecraft.client.renderer.entity.state.CreeperRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HoldingEntityRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.PigRenderState;
import net.minecraft.client.renderer.entity.state.SheepRenderState;
import net.minecraft.client.renderer.entity.state.SkeletonRenderState;
import net.minecraft.client.renderer.entity.state.SlimeRenderState;
import net.minecraft.client.renderer.entity.state.SquidRenderState;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.client.renderer.entity.state.ZombieRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

public final class IsomorphEntityPool {
    private static final int KIND_COUNT = 14;
    private static final int MAX_PER_KIND = 1024;
    private static final int FULL_BRIGHT = 15728880;

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static final ArrayList<EntityRenderState>[] POOLS = new ArrayList[KIND_COUNT];
    private static final int[] CURSORS = new int[KIND_COUNT];
    private static int extractionDepth;
    private static long hits;

    static {
        for (int i = 0; i < KIND_COUNT; i++) {
            POOLS[i] = new ArrayList<>(32);
        }
    }

    private IsomorphEntityPool() {}

    public static void beginExtraction() {
        if (extractionDepth++ == 0) {
            for (int i = 0; i < KIND_COUNT; i++) {
                CURSORS[i] = 0;
            }
        }
    }

    public static void endExtraction() {
        if (extractionDepth > 0) {
            extractionDepth--;
        }
    }

    public static boolean isActive() {
        return extractionDepth > 0;
    }

    public static int classify(EntityRenderer<?, ?> renderer) {
        Class<?> c = renderer.getClass();
        if (c == CowRenderer.class) return 0;
        if (c == PigRenderer.class) return 1;
        if (c == SheepRenderer.class) return 2;
        if (c == ChickenRenderer.class) return 3;
        if (c == CreeperRenderer.class) return 4;
        if (c == SlimeRenderer.class) return 5;
        if (c == SpiderRenderer.class) return 6;
        if (c == CaveSpiderRenderer.class) return 7;
        if (c == SquidRenderer.class) return 8;
        if (c == ItemEntityRenderer.class) return 9;
        if (c == VillagerRenderer.class) return 10;
        if (c == ZombieRenderer.class || c == HuskRenderer.class || c == DrownedRenderer.class) return 11;
        if (c == SkeletonRenderer.class || c == WitherSkeletonRenderer.class || c == StrayRenderer.class) return 12;
        if (c == ArmorStandRenderer.class) return 13;
        return -1;
    }

    public static EntityRenderState acquire(int kind) {
        int idx = CURSORS[kind];
        if (idx >= MAX_PER_KIND) {
            return null;
        }
        ArrayList<EntityRenderState> pool = POOLS[kind];
        if (idx < pool.size()) {
            CURSORS[kind] = idx + 1;
            EntityRenderState state = pool.get(idx);
            resetState(kind, state);
            hits++;
            return state;
        }
        return null;
    }

    public static void recordAllocated(int kind, EntityRenderState state) {
        int idx = CURSORS[kind];
        if (idx < MAX_PER_KIND && idx == POOLS[kind].size()) {
            POOLS[kind].add(state);
            CURSORS[kind] = idx + 1;
        }
    }

    private static void resetState(int kind, EntityRenderState s) {
        s.entityType = null;
        s.x = 0.0;
        s.y = 0.0;
        s.z = 0.0;
        s.ageInTicks = 0.0f;
        s.boundingBoxWidth = 0.0f;
        s.boundingBoxHeight = 0.0f;
        s.eyeHeight = 0.0f;
        s.distanceToCameraSq = 0.0;
        s.isInvisible = false;
        s.isDiscrete = false;
        s.displayFireAnimation = false;
        s.lightCoords = FULL_BRIGHT;
        s.outlineColor = EntityRenderState.NO_OUTLINE;
        s.passengerOffset = null;
        s.nameTag = null;
        s.scoreText = null;
        s.nameTagAttachment = null;
        s.leashStates = null;
        s.shadowRadius = 0.0f;
        s.shadowPieces.clear();

        if (s instanceof LivingEntityRenderState l) {
            l.bodyRot = 0.0f;
            l.yRot = 0.0f;
            l.xRot = 0.0f;
            l.deathTime = 0.0f;
            l.walkAnimationPos = 0.0f;
            l.walkAnimationSpeed = 0.0f;
            l.scale = 1.0f;
            l.ageScale = 1.0f;
            l.ticksSinceKineticHitFeedback = 0.0f;
            l.isUpsideDown = false;
            l.isFullyFrozen = false;
            l.isBaby = false;
            l.isInWater = false;
            l.isAutoSpinAttack = false;
            l.hasRedOverlay = false;
            l.isInvisibleToPlayer = false;
            l.bedOrientation = null;
            l.pose = Pose.STANDING;
            l.headItem.clear();
            l.wornHeadAnimationPos = 0.0f;
            l.wornHeadType = null;
            l.wornHeadProfile = null;
        }

        switch (kind) {
            case 0 -> {
                if (s instanceof CowRenderState cow) {
                    cow.variant = null;
                }
            }
            case 1 -> {
                if (s instanceof PigRenderState pig) {
                    pig.saddle = ItemStack.EMPTY;
                    pig.variant = null;
                }
            }
            case 2 -> {
                if (s instanceof SheepRenderState sheep) {
                    sheep.headEatPositionScale = 0.0f;
                    sheep.headEatAngleScale = 0.0f;
                    sheep.isSheared = false;
                    sheep.woolColor = DyeColor.WHITE;
                    sheep.isJebSheep = false;
                }
            }
            case 3 -> {
                if (s instanceof ChickenRenderState chicken) {
                    chicken.flap = 0.0f;
                    chicken.flapSpeed = 0.0f;
                    chicken.variant = null;
                }
            }
            case 4 -> {
                if (s instanceof CreeperRenderState creeper) {
                    creeper.swelling = 0.0f;
                    creeper.isPowered = false;
                }
            }
            case 5 -> {
                if (s instanceof SlimeRenderState slime) {
                    slime.squish = 0.0f;
                    slime.size = 0;
                }
            }
            case 8 -> {
                if (s instanceof SquidRenderState squid) {
                    squid.tentacleAngle = 0.0f;
                    squid.xBodyRot = 0.0f;
                    squid.zBodyRot = 0.0f;
                }
            }
            case 9 -> {
                if (s instanceof ItemEntityRenderState item) {
                    item.item.clear();
                    item.count = 0;
                    item.seed = 0;
                    item.bobOffset = 0.0f;
                }
            }
            case 10 -> {
                if (s instanceof HoldingEntityRenderState holding) {
                    holding.heldItem.clear();
                }
                if (s instanceof VillagerRenderState villager) {
                    villager.isUnhappy = false;
                    villager.villagerData = null;
                }
            }
            case 11 -> {
                resetHumanoid(s);
                if (s instanceof ZombieRenderState zombie) {
                    zombie.isAggressive = false;
                    zombie.isConverting = false;
                }
            }
            case 12 -> {
                resetHumanoid(s);
                if (s instanceof SkeletonRenderState skeleton) {
                    skeleton.isAggressive = false;
                    skeleton.isShaking = false;
                    skeleton.isHoldingBow = false;
                }
            }
            case 13 -> {
                resetHumanoid(s);
                if (s instanceof ArmorStandRenderState stand) {
                    stand.yRot = 0.0f;
                    stand.wiggle = 0.0f;
                    stand.isMarker = false;
                    stand.isSmall = false;
                    stand.showArms = false;
                    stand.showBasePlate = true;
                    stand.headPose = ArmorStand.DEFAULT_HEAD_POSE;
                    stand.bodyPose = ArmorStand.DEFAULT_BODY_POSE;
                    stand.leftArmPose = ArmorStand.DEFAULT_LEFT_ARM_POSE;
                    stand.rightArmPose = ArmorStand.DEFAULT_RIGHT_ARM_POSE;
                    stand.leftLegPose = ArmorStand.DEFAULT_LEFT_LEG_POSE;
                    stand.rightLegPose = ArmorStand.DEFAULT_RIGHT_LEG_POSE;
                }
            }
            default -> {}
        }
    }

    private static void resetHumanoid(EntityRenderState s) {
        if (s instanceof ArmedEntityRenderState armed) {
            armed.mainArm = HumanoidArm.RIGHT;
            armed.rightArmPose = HumanoidModel.ArmPose.EMPTY;
            armed.rightHandItemState.clear();
            armed.rightHandItemStack = ItemStack.EMPTY;
            armed.leftArmPose = HumanoidModel.ArmPose.EMPTY;
            armed.leftHandItemState.clear();
            armed.leftHandItemStack = ItemStack.EMPTY;
            armed.currentSwing = null;
            armed.swingAnimation = 0.0f;
        }
        if (s instanceof HumanoidRenderState hum) {
            hum.swimAmount = 0.0f;
            hum.speedValue = 1.0f;
            hum.maxCrossbowChargeDuration = 0.0f;
            hum.ticksUsingItem = 0.0f;
            hum.useItemHand = InteractionHand.MAIN_HAND;
            hum.isCrouching = false;
            hum.isFallFlying = false;
            hum.isVisuallySwimming = false;
            hum.isPassenger = false;
            hum.isUsingItem = false;
            hum.elytraRotX = 0.0f;
            hum.elytraRotY = 0.0f;
            hum.elytraRotZ = 0.0f;
            hum.headEquipment = ItemStack.EMPTY;
            hum.chestEquipment = ItemStack.EMPTY;
            hum.legsEquipment = ItemStack.EMPTY;
            hum.feetEquipment = ItemStack.EMPTY;
        }
    }

    private static final int MAX_POOLED_POSES = 8192;
    private static final ArrayList<PoseStack.Pose> POSE_POOL = new ArrayList<>(256);
    private static int poseCursor;
    private static long poseHits;

    private static final int MAX_POOLED_MATRICES = 8192;
    private static final ArrayList<Matrix4f> MATRIX_POOL = new ArrayList<>(256);
    private static int matrixCursor;
    private static long matrixHits;

    public static void resetPosePool() {
        poseCursor = 0;
        matrixCursor = 0;
    }

    public static Matrix4f borrowMatrix4f(Matrix4fc src) {
        if (Thread.currentThread() != IsomorphClient.renderThread) {
            return null;
        }
        int idx = matrixCursor;
        if (idx < MATRIX_POOL.size()) {
            matrixCursor = idx + 1;
            Matrix4f m = MATRIX_POOL.get(idx);
            m.set(src);
            matrixHits++;
            return m;
        }
        return null;
    }

    public static void recordMatrix4f(Matrix4f fresh) {
        if (Thread.currentThread() == IsomorphClient.renderThread
                && matrixCursor == MATRIX_POOL.size()
                && matrixCursor < MAX_POOLED_MATRICES) {
            MATRIX_POOL.add(fresh);
            matrixCursor++;
        }
    }

    public static PoseStack.Pose borrowPose(PoseStack.Pose src) {
        if (Thread.currentThread() != IsomorphClient.renderThread) {
            return null;
        }
        int idx = poseCursor;
        if (idx < POSE_POOL.size()) {
            poseCursor = idx + 1;
            PoseStack.Pose p = POSE_POOL.get(idx);
            p.set(src);
            poseHits++;
            return p;
        }
        return null;
    }

    public static void recordPose(PoseStack.Pose fresh) {
        if (Thread.currentThread() == IsomorphClient.renderThread
                && poseCursor == POSE_POOL.size()
                && poseCursor < MAX_POOLED_POSES) {
            POSE_POOL.add(fresh);
            poseCursor++;
        }
    }

    public static long poseHits() {
        return poseHits;
    }

    public static long hits() {
        return hits + poseHits + matrixHits;
    }

    public static void resetStats() {
        hits = 0L;
        poseHits = 0L;
        matrixHits = 0L;
    }
}
