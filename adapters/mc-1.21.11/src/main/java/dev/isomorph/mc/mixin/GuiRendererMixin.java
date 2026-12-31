package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.isomorph.core.l1.GuiFrameCache;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiTextAccess;
import dev.isomorph.mc.IsomorphGuiTextCache;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.BlitRenderState;
import net.minecraft.client.gui.render.state.ColoredRectangleRenderState;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.gui.render.state.GuiItemRenderState;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.gui.render.state.GuiTextRenderState;
import net.minecraft.client.gui.render.state.TiledBlitRenderState;
import net.minecraft.client.renderer.MappableRingBuffer;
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
    @Shadow @Final GuiRenderState renderState;
    @Shadow @Final private List<?> draws;
    @Shadow @Final private List<?> meshesToDraw;
    @Shadow @Final private Map<VertexFormat, MappableRingBuffer> vertexBuffers;
    @Shadow private int firstDrawIndexAfterBlur;
    @Shadow private void prepare() {}
    @Shadow private void draw(GpuBufferSlice fogParams) {}
    @Shadow private void clearUnusedOversizedItemRenderers() {}

    @Unique private final GuiFrameCache isomorph$guiCache = new GuiFrameCache(1, 2048);
    @Unique private boolean isomorph$retained;
    @Unique private Object[] isomorph$curItemIds = new Object[32];
    @Unique private Object[] isomorph$prevItemIds = new Object[32];
    @Unique private int isomorph$curItemCount;
    @Unique private int isomorph$prevItemCount = -1;
    @Unique private boolean isomorph$snapshotOk;
    @Unique private final FormattedCharSink isomorph$textSink = new FormattedCharSink() {
        @Override
        public boolean accept(int idx, Style style, int cp) {
            if (style.isObfuscated()) {
                GuiRendererMixin.this.isomorph$textOk = false;
                return false;
            }
            TextColor tc = style.getColor();
            int rgb = tc != null ? tc.getValue() : -1;
            Integer sh = style.getShadowColor();
            int flags = (style.isBold() ? 1 : 0)
                    | (style.isItalic() ? 2 : 0)
                    | (style.isUnderlined() ? 4 : 0)
                    | (style.isStrikethrough() ? 8 : 0)
                    | (sh != null ? 16 : 0);
            GuiRendererMixin.this.isomorph$guiCache.recordCustomToken(
                    cp, rgb, flags,
                    ((long) idx << 32) | (System.identityHashCode(style.getFont()) & 0xFFFFFFFFL),
                    sh != null ? (1L << 32) | (sh & 0xFFFFFFFFL) : 0L);
            return true;
        }
    };
    @Unique private boolean isomorph$textOk;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void isomorph$cachedRender(GpuBufferSlice fogParams, CallbackInfo ci) {
        if (!IsomorphClient.enabled) {
            releaseRetainedState();
            return;
        }
        GuiFrameCache.Status status = snapshotGuiState();
        if (status == GuiFrameCache.Status.HIT && this.isomorph$retained && itemIdentitiesEqual()) {

            this.draw(fogParams);
            this.renderState.reset();
            if (IsomorphClient.STATS) IsomorphClient.guiCacheHits++;
            ci.cancel();
            return;
        }

        releaseRetainedState();
        if (IsomorphClient.STATS) IsomorphClient.guiCacheMisses++;

        if (status != GuiFrameCache.Status.UNCACHEABLE) {

            this.prepare();
            this.draw(fogParams);
            this.renderState.reset();
            this.clearUnusedOversizedItemRenderers();
            commitItemIdentities();
            this.isomorph$retained = true;
            ci.cancel();
        }

    }

    @Inject(method = "close", at = @At("HEAD"))
    private void isomorph$onClose(CallbackInfo ci) {
        this.isomorph$retained = false;
        this.isomorph$guiCache.invalidateAll();
        IsomorphGuiTextCache.invalidate();
        this.isomorph$prevItemCount = -1;
    }

    @Unique
    private void releaseRetainedState() {
        if (this.isomorph$retained) {
            for (MappableRingBuffer buf : this.vertexBuffers.values()) {
                buf.rotate();
            }
            this.draws.clear();
            this.meshesToDraw.clear();
            this.firstDrawIndexAfterBlur = Integer.MAX_VALUE;
            this.isomorph$retained = false;
        }
        this.isomorph$prevItemCount = -1;
    }

    @Unique
    private GuiFrameCache.Status snapshotGuiState() {
        GuiFrameCache cache = this.isomorph$guiCache;
        cache.beginStratum(0);
        this.isomorph$curItemCount = 0;
        this.isomorph$snapshotOk = true;

        Window win = Minecraft.getInstance().getWindow();
        cache.recordCustomToken(win.getWidth(), win.getHeight(), win.getGuiScale(), 0x49534F5F475549L, 0L);

        this.renderState.forEachPictureInPicture(pip -> this.isomorph$snapshotOk = false);
        if (!this.isomorph$snapshotOk) {
            cache.markUncacheable();
            return cache.endStratum();
        }

        cache.recordCustomToken(0xB10A, 0, 0, 0L, 0L);
        this.renderState.forEachElement(elem -> {
            if (this.isomorph$snapshotOk && !recordElement(cache, elem)) {
                this.isomorph$snapshotOk = false;
            }
        }, GuiRenderState.TraverseRange.BEFORE_BLUR);

        cache.recordCustomToken(0xB10A, 1, 0, 0L, 0L);
        this.renderState.forEachElement(elem -> {
            if (this.isomorph$snapshotOk && !recordElement(cache, elem)) {
                this.isomorph$snapshotOk = false;
            }
        }, GuiRenderState.TraverseRange.AFTER_BLUR);

        cache.recordCustomToken(0x7E47, 0, 0, 0L, 0L);
        this.renderState.forEachText(text -> {
            if (this.isomorph$snapshotOk && !recordText(cache, text)) {
                this.isomorph$snapshotOk = false;
            }
        });

        cache.recordCustomToken(0x17E3, 0, 0, 0L, 0L);
        this.renderState.forEachItem(item -> {
            if (this.isomorph$snapshotOk && !recordItem(cache, item)) {
                this.isomorph$snapshotOk = false;
            }
        });

        if (!this.isomorph$snapshotOk) {
            cache.markUncacheable();
        }
        return cache.endStratum();
    }

    @Unique
    private boolean recordElement(GuiFrameCache cache, GuiElementRenderState elem) {
        if (elem instanceof BlitRenderState b) {
            Matrix3x2f p = b.pose();
            cache.recordBlit(
                    System.identityHashCode(b.pipeline()),
                    textureIdentity(b.textureSetup()),
                    packScissor(b.scissorArea()),
                    p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                    b.x0(), b.y0(), b.x1(), b.y1(),
                    b.u0(), b.u1(), b.v0(), b.v1(), b.color());
            return true;
        }
        if (elem instanceof TiledBlitRenderState tb) {
            Matrix3x2f p = tb.pose();
            cache.recordBlit(
                    System.identityHashCode(tb.pipeline()) ^ 0x711ED,
                    textureIdentity(tb.textureSetup()),
                    packScissor(tb.scissorArea()),
                    p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                    tb.x0(), tb.y0(), tb.x1(), tb.y1(),
                    tb.u0(), tb.u1(), tb.v0(), tb.v1(), tb.color());
            cache.recordCustomToken(0x711E, tb.tileWidth(), tb.tileHeight(), 0L, 0L);
            return true;
        }
        if (elem instanceof ColoredRectangleRenderState r) {
            Matrix3x2fc p = r.pose();
            cache.recordRect(
                    System.identityHashCode(r.pipeline()),
                    packScissor(r.scissorArea()),
                    p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                    r.x0(), r.y0(), r.x1(), r.y1(),
                    r.col1(), r.col2());
            return true;
        }
        return false;
    }

    @Unique
    private boolean recordText(GuiFrameCache cache, GuiTextRenderState t) {
        Matrix3x2fc p = t.pose;
        Object textObj = t;
        boolean includeEmpty = (textObj instanceof IsomorphGuiTextAccess acc) && acc.isomorph$includeEmpty();
        long tok = (textObj instanceof IsomorphGuiTextAccess acc) ? acc.isomorph$textToken() : 0L;
        int flags = (t.dropShadow ? 1 : 0) | (includeEmpty ? 2 : 0);
        cache.recordGlyph(
                System.identityHashCode(t.font),
                flags,
                packScissor(t.scissor),
                t.backgroundColor,
                p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                (float) t.x, (float) t.y, t.color, t.backgroundColor, 0);
        if (tok > 0L) {

            cache.recordCustomToken(0x7E470001, (int) tok, (int) (tok >>> 32), tok, 0L);
            return true;
        }

        this.isomorph$textOk = true;
        t.text.accept(this.isomorph$textSink);
        return this.isomorph$textOk;
    }

    @Unique
    private boolean recordItem(GuiFrameCache cache, GuiItemRenderState item) {
        var stackState = item.itemStackRenderState();
        if (stackState.isAnimated() || stackState.isOversizedInGui() || item.oversizedItemBounds() != null) {
            return false;
        }
        Object modelId = stackState.getModelIdentity();
        if (modelId == null) return false;
        Matrix3x2f p = item.pose();
        cache.recordGlyph(
                0x17E3,
                item.x(),
                packScissor(item.scissorArea()),
                item.y(),
                p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                0f, 0f, modelId.hashCode(), item.name().hashCode(), 0);
        if (this.isomorph$curItemCount == this.isomorph$curItemIds.length) {
            this.isomorph$curItemIds = Arrays.copyOf(this.isomorph$curItemIds, this.isomorph$curItemIds.length << 1);
        }
        this.isomorph$curItemIds[this.isomorph$curItemCount++] = modelId;
        return true;
    }

    @Unique
    private boolean itemIdentitiesEqual() {
        if (this.isomorph$curItemCount != this.isomorph$prevItemCount) return false;
        for (int i = 0; i < this.isomorph$curItemCount; i++) {
            if (!Objects.equals(this.isomorph$curItemIds[i], this.isomorph$prevItemIds[i])) {
                return false;
            }
        }
        return true;
    }

    @Unique
    private void commitItemIdentities() {
        Object[] tmp = this.isomorph$prevItemIds;
        this.isomorph$prevItemIds = this.isomorph$curItemIds;
        this.isomorph$curItemIds = tmp;
        this.isomorph$prevItemCount = this.isomorph$curItemCount;
    }

    @Unique
    private static int textureIdentity(TextureSetup ts) {
        if (ts == null) return 0;
        int h = System.identityHashCode(ts.texure0());
        h = 31 * h + System.identityHashCode(ts.texure1());
        h = 31 * h + System.identityHashCode(ts.texure2());
        h = 31 * h + System.identityHashCode(ts.sampler0());
        h = 31 * h + System.identityHashCode(ts.sampler1());
        h = 31 * h + System.identityHashCode(ts.sampler2());
        return h;
    }

    @Unique
    private static int packScissor(ScreenRectangle r) {
        if (r == null) return 0;
        int h = r.left();
        h = 31 * h + r.top();
        h = 31 * h + r.width();
        h = 31 * h + r.height();
        return h ^ 0x5C1550A1;
    }
}
