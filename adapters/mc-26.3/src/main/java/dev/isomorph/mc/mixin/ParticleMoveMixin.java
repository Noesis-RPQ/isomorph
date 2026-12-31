package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.particle.EndRodParticle;
import net.minecraft.client.particle.FlameParticle;
import net.minecraft.client.particle.FlyTowardsPositionParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.PortalParticle;
import net.minecraft.client.particle.SuspendedTownParticle;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Particle.class)
public abstract class ParticleMoveMixin {
    @Shadow protected double x;
    @Shadow protected double y;
    @Shadow protected double z;
    @Shadow protected double xd;
    @Shadow protected double zd;
    @Shadow private AABB bb;
    @Shadow protected boolean onGround;
    @Shadow protected boolean hasPhysics;
    @Shadow private boolean stoppedByCollision;

    @Unique private double isomorph$minX;
    @Unique private double isomorph$minY;
    @Unique private double isomorph$minZ;
    @Unique private double isomorph$maxX;
    @Unique private double isomorph$maxY;
    @Unique private double isomorph$maxZ;
    @Unique private boolean isomorph$bbDirty;

    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/Particle;move(DDD)V"))
    private void isomorph$fastTickMove(
            Particle self, double dx, double dy, double dz, Operation<Void> original) {
        if (IsomorphClient.enabled && isomorph$isSimpleNoClipMove(self)) {
            this.isomorph$moveLazyBox(dx, dy, dz);
            return;
        }
        original.call(self, dx, dy, dz);
    }

    @WrapMethod(method = "move")
    private void isomorph$fastNoPhysicsMove(double dx, double dy, double dz, Operation<Void> original) {
        if (!IsomorphClient.enabled || this.hasPhysics || this.stoppedByCollision) {
            original.call(dx, dy, dz);
            return;
        }
        if (dx != 0.0 || dy != 0.0 || dz != 0.0) {
            this.isomorph$moveLazyBox(dx, dy, dz);
        }
        this.onGround = false;
        if (Double.isNaN(dx)) {
            this.xd = 0.0;
        }
        if (Double.isNaN(dz)) {
            this.zd = 0.0;
        }
    }

    @Inject(method = "getBoundingBox", at = @At("HEAD"))
    private void isomorph$materializeLazyBb(CallbackInfoReturnable<AABB> cir) {
        if (this.isomorph$bbDirty) {
            this.bb = new AABB(
                    this.isomorph$minX, this.isomorph$minY, this.isomorph$minZ,
                    this.isomorph$maxX, this.isomorph$maxY, this.isomorph$maxZ);
            this.isomorph$bbDirty = false;
        }
    }

    @Inject(method = "setBoundingBox", at = @At("HEAD"))
    private void isomorph$clearLazyBb(AABB box, CallbackInfo ci) {
        this.isomorph$bbDirty = false;
    }

    @Unique
    private void isomorph$moveLazyBox(double dx, double dy, double dz) {
        if (!this.isomorph$bbDirty) {
            AABB cur = this.bb;
            this.isomorph$minX = cur.minX;
            this.isomorph$minY = cur.minY;
            this.isomorph$minZ = cur.minZ;
            this.isomorph$maxX = cur.maxX;
            this.isomorph$maxY = cur.maxY;
            this.isomorph$maxZ = cur.maxZ;
            this.isomorph$bbDirty = true;
        }
        double minX = this.isomorph$minX + dx;
        double minY = this.isomorph$minY + dy;
        double minZ = this.isomorph$minZ + dz;
        double maxX = this.isomorph$maxX + dx;
        double maxY = this.isomorph$maxY + dy;
        double maxZ = this.isomorph$maxZ + dz;
        this.isomorph$minX = minX;
        this.isomorph$minY = minY;
        this.isomorph$minZ = minZ;
        this.isomorph$maxX = maxX;
        this.isomorph$maxY = maxY;
        this.isomorph$maxZ = maxZ;
        this.x = (minX + maxX) / 2.0;
        this.y = minY;
        this.z = (minZ + maxZ) / 2.0;
    }

    @Unique
    private static boolean isomorph$isSimpleNoClipMove(Particle particle) {
        Class<?> cls = particle.getClass();
        return cls == FlameParticle.class
                || cls == EndRodParticle.class
                || cls == SuspendedTownParticle.class
                || cls == PortalParticle.class
                || cls == FlyTowardsPositionParticle.class;
    }
}
