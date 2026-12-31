package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.isomorph.core.l1.GuiFrameCache;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiTextAccess;
import dev.isomorph.mc.IsomorphGuiTextBatch;
import dev.isomorph.mc.IsomorphGuiTextCache;
import dev.isomorph.mc.IsomorphModules;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.renderer.state.gui.TiledBlitRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSink;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Shadow @Final private GuiRenderState renderState;
    @Shadow @Final private List<?> draws;
    @Shadow @Final private StagedVertexBuffer vertexBuffer;
    @Shadow private int firstDrawIndexAfterBlur;

    @Shadow protected abstract void prepare();
    @Shadow protected abstract void draw();
    @Shadow protected abstract void clearUnusedOversizedItemRenderers();

    @Unique private final GuiFrameCache isomorph$cache = new GuiFrameCache(1, 2048);
    @Unique private final IsomorphGuiTextBatch isomorph$textBatch = new IsomorphGuiTextBatch();
    @Unique private boolean isomorph$retained;
    @Unique private boolean isomorph$snapshotOk;
    @Unique private Object[] isomorph$prevItemIds = new Object[16];
    @Unique private Object[] isomorph$curItemIds = new Object[16];
    @Unique private int isomorph$prevItemCount = -1;
    @Unique private int isomorph$curItemCount;

    @Unique private final Consumer<PictureInPictureRenderState> isomorph$pipReject =
            pip -> this.isomorph$snapshotOk = false;

    @Unique private final Consumer<GuiItemRenderState> isomorph$itemRecorder = item -> {
        if (!this.isomorph$snapshotOk) {
            return;
        }
        var stackState = item.itemStackRenderState();
        if (stackState.isAnimated() || stackState.isOversizedInGui() || item.oversizedItemBounds() != null) {
            this.isomorph$snapshotOk = false;
            return;
        }
        Object modelId = stackState.getModelIdentity();
        if (modelId == null) {
            this.isomorph$snapshotOk = false;
            return;
        }
        Matrix3x2f p = item.pose();
        this.isomorph$cache.recordGlyph(
                0x17E3,
                item.x(),
                packScissor(item.scissorArea()),
                item.y(),
                p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                0f, 0f, modelId.hashCode(), 0, 0);
        if (this.isomorph$curItemCount == this.isomorph$curItemIds.length) {
            this.isomorph$curItemIds = Arrays.copyOf(this.isomorph$curItemIds, this.isomorph$curItemIds.length << 1);
        }
        this.isomorph$curItemIds[this.isomorph$curItemCount++] = modelId;
    };

    @Unique private final FormattedCharSink isomorph$charSink = (index, style, codePoint) -> {
        if (!this.isomorph$snapshotOk) {
            return false;
        }
        if (style.isObfuscated()) {
            this.isomorph$snapshotOk = false;
            return false;
        }
        int styleBits = (style.isBold() ? 1 : 0)
                | (style.isItalic() ? 2 : 0)
                | (style.isUnderlined() ? 4 : 0)
                | (style.isStrikethrough() ? 8 : 0);
        TextColor tc = style.getColor();
        int rgb = tc != null ? (tc.getValue() | 0xFF000000) : 0;
        Integer shadow = style.getShadowColor();
        int shadowBits = shadow != null ? shadow : 0;
        int fontHash = System.identityHashCode(style.getFont());
        this.isomorph$cache.recordGlyphQuad(
                fontHash,
                Float.intBitsToFloat(index),
                Float.intBitsToFloat(codePoint),
                Float.intBitsToFloat(styleBits),
                0.0f, 0.0f, 0.0f, 0.0f, 0.0f,
                rgb, shadowBits, shadow != null ? 1 : 0);
        return true;
    };

    @Unique private final Consumer<GuiTextRenderState> isomorph$textRecorder = ts -> {
        if (!this.isomorph$snapshotOk) {
            return;
        }
        GuiTextRenderStateAccessor acc = (GuiTextRenderStateAccessor) (Object) ts;
        Matrix3x2fc p = ts.pose;
        int flags = (acc.isomorph$dropShadow() ? 1 : 0) | (acc.isomorph$includeEmpty() ? 2 : 0);
        long tok = ((IsomorphGuiTextAccess) (Object) ts).isomorph$textToken();
        if (tok > 0L) {
            this.isomorph$cache.recordTextHeader(
                    System.identityHashCode(acc.isomorph$font()),
                    0x54455855,
                    packScissor(ts.scissor),
                    p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                    (float) acc.isomorph$x(), (float) acc.isomorph$y(),
                    acc.isomorph$color(), acc.isomorph$backgroundColor(),
                    flags, (int) tok);
            this.isomorph$cache.recordCustomToken(0x544F4B, (int) (tok >>> 32), (int) tok, tok, 0L);
            return;
        }
        this.isomorph$cache.recordTextHeader(
                System.identityHashCode(acc.isomorph$font()),
                0x54455854,
                packScissor(ts.scissor),
                p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                (float) acc.isomorph$x(), (float) acc.isomorph$y(),
                acc.isomorph$color(), acc.isomorph$backgroundColor(),
                flags, 0);
        acc.isomorph$text().accept(this.isomorph$charSink);
    };

    @Unique private final Consumer<GuiElementRenderState> isomorph$elemRecorder = el -> {
        if (!this.isomorph$snapshotOk) {
            return;
        }
        if (el instanceof BlitRenderState b) {
            Matrix3x2fc p = b.pose();
            this.isomorph$cache.recordBlit(
                    System.identityHashCode(b.pipeline()),
                    hashTextureSetup(b.textureSetup()),
                    packScissor(b.scissorArea()),
                    p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                    b.x0(), b.y0(), b.x1(), b.y1(),
                    b.u0(), b.u1(), b.v0(), b.v1(),
                    b.color());
        } else if (el instanceof TiledBlitRenderState tb) {
            Matrix3x2f p = tb.pose();
            this.isomorph$cache.recordBlit(
                    System.identityHashCode(tb.pipeline()) ^ 0x711ED,
                    hashTextureSetup(tb.textureSetup()),
                    packScissor(tb.scissorArea()),
                    p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                    tb.x0(), tb.y0(), tb.x1(), tb.y1(),
                    tb.u0(), tb.u1(), tb.v0(), tb.v1(),
                    tb.color());
            this.isomorph$cache.recordCustomToken(0x711E, tb.tileWidth(), tb.tileHeight(), 0L, 0L);
        } else if (el instanceof ColoredRectangleRenderState r) {
            if (!TextureSetup.noTexture().equals(r.textureSetup())) {
                this.isomorph$snapshotOk = false;
                return;
            }
            Matrix3x2fc p = r.pose();
            this.isomorph$cache.recordRect(
                    System.identityHashCode(r.pipeline()),
                    packScissor(r.scissorArea()),
                    p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                    r.x0(), r.y0(), r.x1(), r.y1(),
                    r.col1(), r.col2());
            if (r.scissorArea() != null) {
                ScreenRectangle sc = r.scissorArea();
                this.isomorph$cache.recordTextHeader(
                        0x53434953, sc.left(), sc.top(),
                        0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
                        sc.width(), sc.height(), 0, 0);
            }
        } else {
            this.isomorph$snapshotOk = false;
        }
    };

    @WrapMethod(method = "render")
    private void isomorph$cachedGuiRender(Operation<Void> original) {
        if (!IsomorphClient.enabled
                || !IsomorphModules.GUI
                || this.renderState.panoramaRenderState != null
                || SharedConstants.DEBUG_SHUFFLE_UI_RENDERING_ORDER) {
            isomorph$releaseRetained();
            original.call();
            return;
        }

        IsomorphGuiTextCache.beginFrame();
        GuiFrameCache.Status status = isomorph$snapshotGuiState();
        boolean itemsMatch = status == GuiFrameCache.Status.HIT && isomorph$sameItemIdentities();
        if (itemsMatch && this.isomorph$retained) {
            this.draw();
            this.renderState.reset();
            this.clearUnusedOversizedItemRenderers();
            IsomorphClient.guiCacheHits++;
            return;
        }

        isomorph$releaseRetained();
        if (status == GuiFrameCache.Status.UNCACHEABLE) {
            IsomorphClient.guiCacheMisses++;
            original.call();
            return;
        }

        IsomorphClient.guiCacheMisses++;
        isomorph$commitItemIdentities();
        this.prepare();
        this.vertexBuffer.upload();
        RenderSystem.resizeAllAutoStorageIndexBuffers();
        this.draw();
        this.renderState.reset();
        this.clearUnusedOversizedItemRenderers();
        this.isomorph$retained = true;
    }

    @Unique
    private boolean isomorph$sameItemIdentities() {
        int n = this.isomorph$curItemCount;
        if (n != this.isomorph$prevItemCount) return false;
        for (int i = 0; i < n; i++) {
            if (!Objects.equals(this.isomorph$prevItemIds[i], this.isomorph$curItemIds[i])) {
                return false;
            }
        }
        return true;
    }

    @Unique
    private void isomorph$commitItemIdentities() {
        int n = this.isomorph$curItemCount;
        if (this.isomorph$prevItemIds.length < n) {
            this.isomorph$prevItemIds = new Object[Math.max(16, n)];
        }
        System.arraycopy(this.isomorph$curItemIds, 0, this.isomorph$prevItemIds, 0, n);
        if (this.isomorph$prevItemCount > n) {
            Arrays.fill(this.isomorph$prevItemIds, n, this.isomorph$prevItemCount, null);
        }
        this.isomorph$prevItemCount = n;
    }

    @Inject(method = "prepareText", at = @At("HEAD"), cancellable = true)
    private void isomorph$prepareTextBatched(CallbackInfo ci) {
        if (!IsomorphClient.enabled
                || !IsomorphModules.GUI
                || Thread.currentThread() != IsomorphClient.renderThread) {
            return;
        }
        this.isomorph$textBatch.prepareText(this.renderState);
        ci.cancel();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void isomorph$onClose(CallbackInfo ci) {
        isomorph$releaseRetained();
        this.isomorph$textBatch.close();
    }

    @Unique
    private void isomorph$releaseRetained() {
        if (this.isomorph$retained) {
            this.vertexBuffer.endDraw();
            this.vertexBuffer.endFrame();
            this.draws.clear();
            this.firstDrawIndexAfterBlur = Integer.MAX_VALUE;
            this.isomorph$retained = false;
        }
        this.isomorph$prevItemCount = -1;
    }

    @Unique
    private GuiFrameCache.Status isomorph$snapshotGuiState() {
        this.isomorph$curItemCount = 0;
        this.isomorph$snapshotOk = true;
        this.renderState.forEachPictureInPicture(this.isomorph$pipReject);
        if (!this.isomorph$snapshotOk) {
            this.isomorph$cache.invalidateAll();
            return GuiFrameCache.Status.UNCACHEABLE;
        }

        Window win = Minecraft.getInstance().getWindow();
        GuiRenderStateAccessor rsAcc = (GuiRenderStateAccessor) (Object) this.renderState;
        int strataCount = rsAcc.isomorph$strata().size();
        int blurIdx = rsAcc.isomorph$firstStratumAfterBlur();
        GuiFrameCache cache = this.isomorph$cache;
        cache.beginStratum(0);
        cache.recordTextHeader(
                IsomorphClient.resourceReloadEpoch,
                win.getGuiScaledWidth(),
                win.getGuiScaledHeight(),
                (float) win.getGuiScale(), (float) win.getWidth(), (float) win.getHeight(),
                this.renderState.isHudHidden ? 1.0f : 0.0f, 0.0f, 0.0f,
                0.0f, 0.0f, strataCount, blurIdx, 0, 0);

        if (blurIdx < strataCount) {
            this.renderState.forEachText(t -> this.isomorph$snapshotOk = false);
            if (!this.isomorph$snapshotOk) {
                cache.markUncacheable();
                return cache.endStratum();
            }
        } else {
            this.renderState.forEachText(this.isomorph$textRecorder);
            if (!this.isomorph$snapshotOk) {
                cache.markUncacheable();
                return cache.endStratum();
            }
        }
        this.renderState.forEachElement(this.isomorph$elemRecorder, GuiRenderState.TraverseRange.BEFORE_BLUR);
        if (!this.isomorph$snapshotOk) {
            cache.markUncacheable();
            return cache.endStratum();
        }
        cache.recordTextHeader(0x7B107B10, 0, 0, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0, 0, 0, 0);
        this.renderState.forEachElement(this.isomorph$elemRecorder, GuiRenderState.TraverseRange.AFTER_BLUR);
        if (!this.isomorph$snapshotOk) {
            cache.markUncacheable();
            return cache.endStratum();
        }
        cache.recordCustomToken(0x17E3, 0, 0, 0L, 0L);
        this.renderState.forEachItem(this.isomorph$itemRecorder);
        if (!this.isomorph$snapshotOk) {
            cache.markUncacheable();
        }
        return cache.endStratum();
    }

    @Unique
    private static int packScissor(ScreenRectangle r) {
        if (r == null) {
            return 0x7FFFFFFF;
        }
        int h = r.left();
        h = 31 * h + r.top();
        h = 31 * h + r.width();
        h = 31 * h + r.height();
        return h;
    }

    @Unique
    private static int hashTextureSetup(TextureSetup ts) {
        if (ts == null) {
            return 0;
        }
        int h = System.identityHashCode(ts.texure0());
        h = 31 * h + System.identityHashCode(ts.texure1());
        h = 31 * h + System.identityHashCode(ts.texure2());
        h = 31 * h + System.identityHashCode(ts.sampler0());
        h = 31 * h + System.identityHashCode(ts.sampler1());
        h = 31 * h + System.identityHashCode(ts.sampler2());
        return h;
    }
}
