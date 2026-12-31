package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphLightCache;
import dev.isomorph.mc.IsomorphModules;
import dev.isomorph.mc.IsomorphShadowCache;
import dev.isomorph.mc.IsomorphVisibility;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.ArmorStandRenderer;
import net.minecraft.client.renderer.entity.BoatRenderer;
import net.minecraft.client.renderer.entity.CaveSpiderRenderer;
import net.minecraft.client.renderer.entity.ChickenRenderer;
import net.minecraft.client.renderer.entity.CowRenderer;
import net.minecraft.client.renderer.entity.CreeperRenderer;
import net.minecraft.client.renderer.entity.DrownedRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.HuskRenderer;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.client.renderer.entity.PigRenderer;
import net.minecraft.client.renderer.entity.RaftRenderer;
import net.minecraft.client.renderer.entity.SheepRenderer;
import net.minecraft.client.renderer.entity.SkeletonRenderer;
import net.minecraft.client.renderer.entity.SlimeRenderer;
import net.minecraft.client.renderer.entity.SpectralArrowRenderer;
import net.minecraft.client.renderer.entity.SpiderRenderer;
import net.minecraft.client.renderer.entity.SquidRenderer;
import net.minecraft.client.renderer.entity.StrayRenderer;
import net.minecraft.client.renderer.entity.TippableArrowRenderer;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.client.renderer.entity.WitherSkeletonRenderer;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.ArmorStandRenderState;
import net.minecraft.client.renderer.entity.state.ArrowRenderState;
import net.minecraft.client.renderer.entity.state.BoatRenderState;
import net.minecraft.client.renderer.entity.state.ChickenRenderState;
import net.minecraft.client.renderer.entity.state.CowRenderState;
import net.minecraft.client.renderer.entity.state.CreeperRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HoldingEntityRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.entity.state.ItemFrameRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.PigRenderState;
import net.minecraft.client.renderer.entity.state.SheepRenderState;
import net.minecraft.client.renderer.entity.state.SkeletonRenderState;
import net.minecraft.client.renderer.entity.state.SlimeRenderState;
import net.minecraft.client.renderer.entity.state.SquidRenderState;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.client.renderer.entity.state.ZombieRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwingAnimationType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityRenderDispatcherMixin<T extends Entity, S extends EntityRenderState> {
    @Unique private static final int ISOMORPH_MAX_STATE_POOL = 4096;

    @Shadow protected abstract boolean affectedByCulling(T entity);
    @Shadow protected abstract AABB getBoundingBoxForCulling(T entity);
    @Shadow protected abstract float getShadowRadius(S state);
    @Shadow protected abstract float getShadowStrength(S state);

    @Unique private byte isomorph$poolKind;
    @Unique private ArrayList<S> isomorph$statePool;
    @Unique private int isomorph$statePoolEpoch;
    @Unique private int isomorph$statePoolClearEpoch;
    @Unique private int isomorph$statePoolIndex;
    @Unique private int isomorph$statePoolMaxUncleared;

    @WrapOperation(
            method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;createRenderState()Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private S isomorph$borrowEntityRenderState(EntityRenderer<T, S> self, Operation<S> original) {
        if (!IsomorphClient.enabled || !IsomorphBlockEntityCache.isEntityExtractionActive()
                || Thread.currentThread() != IsomorphClient.renderThread) {
            return original.call(self);
        }
        byte kind = this.isomorph$poolKind;
        if (kind == 0) {
            kind = isomorph$classifyRenderer(self.getClass());
            this.isomorph$poolKind = kind;
        }
        if (kind < 0) {
            return original.call(self);
        }

        int clearEpoch = IsomorphBlockEntityCache.entityPoolClearEpoch();
        if (this.isomorph$statePoolClearEpoch != clearEpoch) {
            if (this.isomorph$statePool != null) {
                this.isomorph$statePool.clear();
            }
            this.isomorph$statePoolClearEpoch = clearEpoch;
            this.isomorph$statePoolEpoch = 0;
            this.isomorph$statePoolIndex = 0;
            this.isomorph$statePoolMaxUncleared = 0;
        }

        int epoch = IsomorphBlockEntityCache.entityPoolEpoch();
        if (this.isomorph$statePoolEpoch != epoch) {
            ArrayList<S> pool = this.isomorph$statePool;
            if (pool != null) {
                int usedPrev = this.isomorph$statePoolIndex;
                int maxUncl = this.isomorph$statePoolMaxUncleared;
                for (int i = usedPrev; i < maxUncl; i++) {
                    isomorph$resetState(pool.get(i), kind);
                }
                this.isomorph$statePoolMaxUncleared = usedPrev;
            }
            this.isomorph$statePoolEpoch = epoch;
            this.isomorph$statePoolIndex = 0;
        }

        int idx = this.isomorph$statePoolIndex;
        if (idx >= ISOMORPH_MAX_STATE_POOL) {
            return original.call(self);
        }
        this.isomorph$statePoolIndex = idx + 1;
        if (idx + 1 > this.isomorph$statePoolMaxUncleared) {
            this.isomorph$statePoolMaxUncleared = idx + 1;
        }

        ArrayList<S> pool = this.isomorph$statePool;
        if (pool == null) {
            pool = new ArrayList<>(64);
            this.isomorph$statePool = pool;
        }
        if (idx < pool.size()) {
            S reused = pool.get(idx);
            isomorph$resetState(reused, kind);
            return reused;
        }
        S fresh = original.call(self);
        pool.add(fresh);
        return fresh;
    }

    @Unique
    private static byte isomorph$classifyRenderer(Class<?> cls) {
        if (cls == CowRenderer.class) return 1;
        if (cls == PigRenderer.class) return 2;
        if (cls == SheepRenderer.class) return 3;
        if (cls == ChickenRenderer.class) return 4;
        if (cls == CreeperRenderer.class) return 5;
        if (cls == SpiderRenderer.class || cls == CaveSpiderRenderer.class) return 6;
        if (cls == SlimeRenderer.class) return 7;
        if (cls == SquidRenderer.class) return 8;
        if (cls == ItemEntityRenderer.class) return 9;
        if (cls == VillagerRenderer.class) return 10;
        if (cls == ZombieRenderer.class || cls == HuskRenderer.class || cls == DrownedRenderer.class) return 11;
        if (cls == SkeletonRenderer.class || cls == WitherSkeletonRenderer.class || cls == StrayRenderer.class) return 12;
        if (cls == ArmorStandRenderer.class) return 13;
        if (cls == ItemFrameRenderer.class) return 14;
        if (cls == TippableArrowRenderer.class || cls == SpectralArrowRenderer.class) return 15;
        if (cls == BoatRenderer.class || cls == RaftRenderer.class) return 16;
        return -1;
    }

    @Unique
    private static void isomorph$resetState(EntityRenderState state, byte kind) {
        state.entityType = null;
        state.x = 0.0;
        state.y = 0.0;
        state.z = 0.0;
        state.ageInTicks = 0.0f;
        state.boundingBoxWidth = 0.0f;
        state.boundingBoxHeight = 0.0f;
        state.eyeHeight = 0.0f;
        state.distanceToCameraSq = 0.0;
        state.isInvisible = false;
        state.isDiscrete = false;
        state.displayFireAnimation = false;
        state.lightCoords = 15728880;
        state.outlineColor = 0;
        state.passengerOffset = null;
        state.nameTag = null;
        state.nameTagAttachment = null;
        state.leashStates = null;
        state.shadowRadius = 0.0f;
        state.shadowPieces.clear();

        if (kind == 9) {
            if (state instanceof ItemEntityRenderState item) {
                item.item.clear();
                item.count = 0;
                item.seed = 0;
                item.bobOffset = 0.0f;
            }
            return;
        }
        if (kind == 14) {
            if (state instanceof ItemFrameRenderState frame) {
                frame.direction = Direction.NORTH;
                frame.item.clear();
                frame.rotation = 0;
                frame.isGlowFrame = false;
                frame.mapId = null;
                frame.mapRenderState.texture = null;
                frame.mapRenderState.decorations.clear();
            }
            return;
        }
        if (kind == 15) {
            if (state instanceof ArrowRenderState arrow) {
                arrow.xRot = 0.0f;
                arrow.yRot = 0.0f;
                arrow.shake = 0.0f;
            }
            return;
        }
        if (kind == 16) {
            if (state instanceof BoatRenderState boat) {
                boat.yRot = 0.0f;
                boat.hurtDir = 0;
                boat.hurtTime = 0.0f;
                boat.damageTime = 0.0f;
                boat.bubbleAngle = 0.0f;
                boat.isUnderWater = false;
                boat.rowingTimeLeft = 0.0f;
                boat.rowingTimeRight = 0.0f;
            }
            return;
        }

        if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 0.0f;
            living.yRot = 0.0f;
            living.xRot = 0.0f;
            living.deathTime = 0.0f;
            living.walkAnimationPos = 0.0f;
            living.walkAnimationSpeed = 0.0f;
            living.scale = 1.0f;
            living.ageScale = 1.0f;
            living.ticksSinceKineticHitFeedback = 0.0f;
            living.isUpsideDown = false;
            living.isFullyFrozen = false;
            living.isBaby = false;
            living.isInWater = false;
            living.isAutoSpinAttack = false;
            living.hasRedOverlay = false;
            living.isInvisibleToPlayer = false;
            living.bedOrientation = null;
            living.pose = Pose.STANDING;
            living.headItem.clear();
            living.wornHeadAnimationPos = 0.0f;
            living.wornHeadType = null;
            living.wornHeadProfile = null;
        }

        if (state instanceof ArmedEntityRenderState armed) {
            armed.mainArm = HumanoidArm.RIGHT;
            armed.rightArmPose = HumanoidModel.ArmPose.EMPTY;
            armed.rightHandItemState.clear();
            armed.rightHandItemStack = ItemStack.EMPTY;
            armed.leftArmPose = HumanoidModel.ArmPose.EMPTY;
            armed.leftHandItemState.clear();
            armed.leftHandItemStack = ItemStack.EMPTY;
            armed.swingAnimationType = SwingAnimationType.WHACK;
            armed.attackTime = 0.0f;
        }
        if (state instanceof HumanoidRenderState hum) {
            hum.swimAmount = 0.0f;
            hum.speedValue = 1.0f;
            hum.maxCrossbowChargeDuration = 0.0f;
            hum.ticksUsingItem = 0.0f;
            hum.attackArm = HumanoidArm.RIGHT;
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

        switch (kind) {
            case 1 -> {
                if (state instanceof CowRenderState cow) {
                    cow.variant = null;
                }
            }
            case 2 -> {
                if (state instanceof PigRenderState pig) {
                    pig.saddle = ItemStack.EMPTY;
                    pig.variant = null;
                }
            }
            case 3 -> {
                if (state instanceof SheepRenderState sheep) {
                    sheep.woolColor = DyeColor.WHITE;
                    sheep.isSheared = false;
                    sheep.isJebSheep = false;
                }
            }
            case 4 -> {
                if (state instanceof ChickenRenderState chicken) {
                    chicken.variant = null;
                }
            }
            case 5 -> {
                if (state instanceof CreeperRenderState creeper) {
                    creeper.swelling = 0.0f;
                    creeper.isPowered = false;
                }
            }
            case 7 -> {
                if (state instanceof SlimeRenderState slime) {
                    slime.squish = 0.0f;
                    slime.size = 0;
                }
            }
            case 8 -> {
                if (state instanceof SquidRenderState squid) {
                    squid.tentacleAngle = 0.0f;
                    squid.xBodyRot = 0.0f;
                    squid.zBodyRot = 0.0f;
                }
            }
            case 10 -> {
                if (state instanceof HoldingEntityRenderState holding) {
                    holding.heldItem.clear();
                }
                if (state instanceof VillagerRenderState villager) {
                    villager.isUnhappy = false;
                    villager.villagerData = null;
                }
            }
            case 11 -> {
                if (state instanceof ZombieRenderState zombie) {
                    zombie.isAggressive = false;
                    zombie.isConverting = false;
                }
            }
            case 12 -> {
                if (state instanceof SkeletonRenderState skel) {
                    skel.isAggressive = false;
                    skel.isShaking = false;
                    skel.isHoldingBow = false;
                }
            }
            case 13 -> {
                if (state instanceof ArmorStandRenderState stand) {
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
            default -> {

            }
        }
    }

    @Inject(method = "shouldRender", at = @At("RETURN"), cancellable = true)
    private void isomorph$cullOccludedEntity(
            T entity, Frustum frustum, double camX, double camY, double camZ,
            CallbackInfoReturnable<Boolean> cir) {
        if (IsomorphVisibility.isActive() && cir.getReturnValueZ() && this.affectedByCulling(entity)
                && !Minecraft.getInstance().debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES)
                && IsomorphVisibility.isEntityOccluded(entity, this.getBoundingBoxForCulling(entity), camX, camY, camZ)) {
            cir.setReturnValue(false);
        }
    }

    @WrapOperation(
            method = "finalizeRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;extractShadow(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/Minecraft;Lnet/minecraft/world/level/Level;)V"))
    private void isomorph$fastExtractShadow(
            EntityRenderer<T, S> self, S state, Minecraft mc, Level level,
            Operation<Void> original) {
        if (IsomorphClient.enabled && IsomorphModules.LIGHT) {
            IsomorphShadowCache.extractShadowFast(
                    state, mc, level, this.getShadowRadius(state), this.getShadowStrength(state));
        } else {
            original.call(self, state, mc, level);
        }
    }

    @WrapOperation(
            method = "extractShadowPiece",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos$MutableBlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos isomorph$zeroAllocBelow(BlockPos.MutableBlockPos pos, Operation<BlockPos> original) {
        return IsomorphClient.enabled && IsomorphModules.LIGHT ? IsomorphLightCache.belowOf(pos) : original.call(pos);
    }

    @WrapOperation(
            method = "extractShadowPiece",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMaxLocalRawBrightness(Lnet/minecraft/core/BlockPos;)I"))
    private int isomorph$cachedShadowBrightness(Level level, BlockPos pos, Operation<Integer> original) {
        return IsomorphClient.enabled && IsomorphModules.LIGHT
                ? IsomorphLightCache.getShadowBrightness(level, pos, original)
                : original.call(level, pos);
    }
}
