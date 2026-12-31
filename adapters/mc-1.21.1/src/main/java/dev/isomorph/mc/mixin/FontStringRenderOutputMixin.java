package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.font.GlyphInfo;
import dev.isomorph.mc.IsomorphAsciiFontSet;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.client.gui.Font$StringRenderOutput")
public final class FontStringRenderOutputMixin {
    @WrapOperation(
            method = "accept",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/font/FontSet;getGlyph(I)Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;"))
    private BakedGlyph isomorph$fastAsciiGlyph(
            FontSet fontSet, int codePoint, Operation<BakedGlyph> original) {
        if (IsomorphClient.enabled && (codePoint & ~127) == 0 && fontSet instanceof IsomorphAsciiFontSet fast) {
            BakedGlyph cached = fast.isomorph$getAsciiGlyph(codePoint);
            if (cached != null) {
                IsomorphClient.fontAsciiHits++;
                return cached;
            }
            BakedGlyph glyph = original.call(fontSet, codePoint);
            if (glyph != null) {
                fast.isomorph$putAsciiGlyph(codePoint, glyph);
                IsomorphClient.fontAsciiMisses++;
            }
            return glyph;
        }
        return original.call(fontSet, codePoint);
    }

    @WrapOperation(
            method = "accept",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/font/FontSet;getGlyphInfo(IZ)Lcom/mojang/blaze3d/font/GlyphInfo;"))
    private GlyphInfo isomorph$fastAsciiInfo(
            FontSet fontSet, int codePoint, boolean nonFishy, Operation<GlyphInfo> original) {
        if (IsomorphClient.enabled && (codePoint & ~127) == 0 && fontSet instanceof IsomorphAsciiFontSet fast) {
            GlyphInfo cached = fast.isomorph$getAsciiInfo(codePoint, nonFishy);
            if (cached != null) {
                IsomorphClient.fontAsciiHits++;
                return cached;
            }
            GlyphInfo info = original.call(fontSet, codePoint, nonFishy);
            if (info != null) {
                fast.isomorph$putAsciiInfo(codePoint, nonFishy, info);
                IsomorphClient.fontAsciiMisses++;
            }
            return info;
        }
        return original.call(fontSet, codePoint, nonFishy);
    }
}
