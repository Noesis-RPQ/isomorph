package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AttributeMap.class)
public final class AttributeMapMixin {
    @Shadow @Final private Map<Holder<Attribute>, AttributeInstance> attributes;
    @Shadow @Final private AttributeSupplier supplier;

    @Unique private AttributeInstance isomorph$scaleInst;
    @Unique private double isomorph$scaleDefault;
    @Unique private boolean isomorph$scaleDefaultSet;
    @Unique private Holder<Attribute> isomorph$mruHolder;
    @Unique private AttributeInstance isomorph$mruInst;
    @Unique private Holder<Attribute> isomorph$mruHolder2;
    @Unique private AttributeInstance isomorph$mruInst2;
    @Unique private Holder<Attribute> isomorph$nullMruHolder;
    @Unique private Holder<Attribute> isomorph$nullMruHolder2;
    @Unique private int isomorph$nullMruSize = -1;
    @Unique private Holder<Attribute> isomorph$defMruHolder;
    @Unique private double isomorph$defMruVal;

    @Inject(method = "getValue", at = @At("HEAD"), cancellable = true)
    private void isomorph$fastGetValue(Holder<Attribute> holder, CallbackInfoReturnable<Double> cir) {
        if (!IsomorphClient.enabled) {
            return;
        }
        if (holder == Attributes.SCALE) {
            AttributeInstance inst = this.isomorph$scaleInst;
            if (inst != null) {
                cir.setReturnValue(inst.getValue());
                return;
            }
            if (this.isomorph$scaleDefaultSet) {
                cir.setReturnValue(this.isomorph$scaleDefault);
                return;
            }
            AttributeInstance found = this.attributes.isEmpty() ? null : this.attributes.get(holder);
            if (found != null) {
                this.isomorph$scaleInst = found;
                cir.setReturnValue(found.getValue());
            } else {
                double val = this.supplier.getValue(holder);
                this.isomorph$scaleDefault = val;
                this.isomorph$scaleDefaultSet = true;
                cir.setReturnValue(val);
            }
            return;
        }
        if (holder == this.isomorph$mruHolder && this.isomorph$mruInst != null) {
            cir.setReturnValue(this.isomorph$mruInst.getValue());
            return;
        }
        if (holder == this.isomorph$mruHolder2 && this.isomorph$mruInst2 != null) {
            cir.setReturnValue(this.isomorph$mruInst2.getValue());
            return;
        }
        if (this.attributes.isEmpty()) {
            if (holder == this.isomorph$defMruHolder) {
                cir.setReturnValue(this.isomorph$defMruVal);
                return;
            }
            double val = this.supplier.getValue(holder);
            this.isomorph$defMruHolder = holder;
            this.isomorph$defMruVal = val;
            cir.setReturnValue(val);
        }
    }

    @Inject(method = "getInstance", at = @At("HEAD"), cancellable = true)
    private void isomorph$fastGetInstance(Holder<Attribute> holder, CallbackInfoReturnable<AttributeInstance> cir) {
        if (!IsomorphClient.enabled) {
            return;
        }
        if (holder == Attributes.SCALE && this.isomorph$scaleInst != null) {
            cir.setReturnValue(this.isomorph$scaleInst);
            return;
        }
        if (holder == this.isomorph$mruHolder && this.isomorph$mruInst != null) {
            cir.setReturnValue(this.isomorph$mruInst);
            return;
        }
        if (holder == this.isomorph$mruHolder2 && this.isomorph$mruInst2 != null) {
            cir.setReturnValue(this.isomorph$mruInst2);
            return;
        }
        int sz = this.attributes.size();
        if (sz == this.isomorph$nullMruSize
                && (holder == this.isomorph$nullMruHolder || holder == this.isomorph$nullMruHolder2)) {
            cir.setReturnValue(null);
            return;
        }
        if (sz == 0) {
            return;
        }
        AttributeInstance existing = this.attributes.get(holder);
        if (existing != null) {
            this.isomorph$recordPositive(holder, existing);
            cir.setReturnValue(existing);
        }
    }

    @Inject(method = "getInstance", at = @At("RETURN"))
    private void isomorph$recordInstance(Holder<Attribute> holder, CallbackInfoReturnable<AttributeInstance> cir) {
        AttributeInstance inst = cir.getReturnValue();
        if (inst != null) {
            this.isomorph$recordPositive(holder, inst);
        } else if (holder != null) {
            if (holder != this.isomorph$nullMruHolder) {
                this.isomorph$nullMruHolder2 = this.isomorph$nullMruHolder;
                this.isomorph$nullMruHolder = holder;
            }
            this.isomorph$nullMruSize = this.attributes.size();
        }
    }

    @Unique
    private void isomorph$recordPositive(Holder<Attribute> holder, AttributeInstance inst) {
        if (holder == Attributes.SCALE) {
            this.isomorph$scaleInst = inst;
        }
        if (holder != this.isomorph$mruHolder) {
            this.isomorph$mruHolder2 = this.isomorph$mruHolder;
            this.isomorph$mruInst2 = this.isomorph$mruInst;
            this.isomorph$mruHolder = holder;
        }
        this.isomorph$mruInst = inst;
    }

    @Inject(method = "hasAttribute", at = @At("HEAD"), cancellable = true)
    private void isomorph$fastHasAttribute(Holder<Attribute> holder, CallbackInfoReturnable<Boolean> cir) {
        if (!IsomorphClient.enabled) {
            return;
        }
        if ((holder == this.isomorph$mruHolder && this.isomorph$mruInst != null)
                || (holder == this.isomorph$mruHolder2 && this.isomorph$mruInst2 != null)
                || (holder == Attributes.SCALE && this.isomorph$scaleInst != null)) {
            cir.setReturnValue(Boolean.TRUE);
            return;
        }
        if (this.attributes.size() == this.isomorph$nullMruSize
                && (holder == this.isomorph$nullMruHolder || holder == this.isomorph$nullMruHolder2)) {
            cir.setReturnValue(Boolean.FALSE);
        }
    }

    @Inject(method = "onAttributeModified", at = @At("HEAD"))
    private void isomorph$onModified(AttributeInstance inst, CallbackInfo ci) {
        if (inst != null && inst.getAttribute() == Attributes.SCALE) {
            this.isomorph$scaleInst = inst;
        }
    }
}
