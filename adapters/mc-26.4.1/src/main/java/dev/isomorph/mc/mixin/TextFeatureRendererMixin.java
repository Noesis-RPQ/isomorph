package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGlyphVertexCache;
import dev.isomorph.mc.IsomorphGuiTextCache;
import dev.isomorph.mc.IsomorphSubmitArena;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextFeatureRenderer.class)
public abstract class TextFeatureRendererMixin extends RenderTypeFeatureRenderer<TextFeatureRenderer.Submit> {
    @Unique private static final boolean ISOMORPH$FORCE_LOCAL_TEXT =
            Boolean.getBoolean("isomorph.forceLocalText");
    @Unique private IsomorphSubmitArena.ReusableGlyphVisitor isomorph$glyphVisitor;
    @Unique private final long[] isomorph$keyScratch = new long[2];

    @Unique
    private IsomorphSubmitArena.ReusableGlyphVisitor isomorph$visitor() {
        IsomorphSubmitArena.ReusableGlyphVisitor v = this.isomorph$glyphVisitor;
        if (v == null) {
            v = new IsomorphSubmitArena.ReusableGlyphVisitor(this::getVertexBuilder);
            this.isomorph$glyphVisitor = v;
        }
        return v;
    }

    @Inject(method = "buildGroup", at = @At("HEAD"), cancellable = true)
    @SuppressWarnings({"rawtypes"})
    private void isomorph$drainTextArena(
            FeatureFrameContext ctx, List<TextFeatureRenderer.Submit> submits, CallbackInfo ci) {
        int size = submits.size();
        if (size == 0) {
            return;
        }
        List raw = submits;
        if (size == 1 && raw.get(0) instanceof IsomorphSubmitArena.TextSentinel sentinel) {
            isomorph$renderArena(ctx.font(), sentinel.arena);
            ci.cancel();
            return;
        }
        boolean hasSentinel = false;
        for (int i = 0; i < size; i++) {
            if (raw.get(i) instanceof IsomorphSubmitArena.TextSentinel) {
                hasSentinel = true;
                break;
            }
        }
        if (!hasSentinel) {
            return;
        }
        Font font = ctx.font();
        for (int i = 0; i < size; i++) {
            Object obj = raw.get(i);
            if (obj instanceof IsomorphSubmitArena.TextSentinel sentinel) {
                isomorph$renderArena(font, sentinel.arena);
            } else if (obj instanceof TextFeatureRenderer.Submit sub) {
                isomorph$renderVanillaSubmit(font, sub);
            }
        }
        ci.cancel();
    }

    @Unique
    private void isomorph$renderArena(Font font, IsomorphSubmitArena arena) {
        int n = arena.textCount;
        try {
            IsomorphSubmitArena.ReusableGlyphVisitor visitor = isomorph$visitor();
            visitor.resetBatchCache();
            boolean slabEnabled = IsomorphClient.enabled
                    && !IsomorphClient.camPosMoved && !ISOMORPH$FORCE_LOCAL_TEXT;
            if (slabEnabled && dev.isomorph.mc.IsomorphTextArenaCache.tryReplayArena(font, arena, visitor)) {
                return;
            }
            Matrix4f pose = visitor.pose;
            float[] xs = arena.tX;
            float[] ys = arena.tY;
            FormattedCharSequence[] strs = arena.tStrings;
            Font.DisplayMode[] modes = arena.tModes;
            boolean[] shadows = arena.tShadows;
            int[] lights = arena.tLights;
            int[] colors = arena.tColors;
            int[] bgs = arena.tBgColors;
            int[] outlines = arena.tOutlineColors;
            long[] key2 = this.isomorph$keyScratch;
            boolean cacheable = IsomorphClient.enabled;
            boolean trackArena = slabEnabled && dev.isomorph.mc.IsomorphTextArenaCache.allImmutableSignLines(arena, n);
            if (trackArena) {
                visitor.beginArenaTrack();
            }

            for (int i = 0; i < n; i++) {
                FormattedCharSequence str = strs[i];
                float x = xs[i];
                float y = ys[i];
                int color = colors[i];
                boolean shadow = shadows[i];
                int bg = bgs[i];
                int outline = outlines[i];
                int light = lights[i];
                Font.DisplayMode mode = modes[i];

                if (cacheable && outline == 0) {
                    if (IsomorphGuiTextCache.lookupOrPrepare(font, str, x, y, color, shadow, false, bg)) {
                        IsomorphGuiTextCache.LookupResult res = IsomorphGuiTextCache.result();
                        if (slabEnabled) {
                            if (IsomorphGlyphVertexCache.tryReplayArena(
                                    arena, i, visitor, res.token, 0, mode, light, key2)) {
                                continue;
                            }
                            arena.loadTextPose(i, pose);
                            visitor.lightCoords = light;
                            visitor.displayMode = mode;
                            IsomorphGlyphVertexCache.captureAndStore(res.prepared, visitor, key2[0], key2[1], light);
                            continue;
                        }
                        if (dev.isomorph.mc.IsomorphLocalTextCache.tryReplayArena(
                                arena, i, visitor, res.token, 0, mode, light)) {
                            continue;
                        }
                        arena.loadTextPose(i, pose);
                        visitor.lightCoords = light;
                        visitor.displayMode = mode;
                        dev.isomorph.mc.IsomorphLocalTextCache.captureAndStore(
                                res.prepared, visitor, res.token, 0, mode);
                        continue;
                    }
                } else if (cacheable) {
                    if (IsomorphGuiTextCache.lookupOrPrepare(font, str, x, y, color, false, false, 0)) {
                        IsomorphGuiTextCache.LookupResult res = IsomorphGuiTextCache.result();
                        if (slabEnabled) {
                            long token = res.token;
                            if (!IsomorphGlyphVertexCache.tryReplayArena(
                                    arena, i, visitor, token, outline, Font.DisplayMode.NORMAL, light, key2)) {
                                arena.loadTextPose(i, pose);
                                visitor.lightCoords = light;
                                visitor.displayMode = Font.DisplayMode.NORMAL;
                                Font.PreparedText outPrep = font.prepare8xTextOutline(str, x, y, outline);
                                IsomorphGlyphVertexCache.captureAndStore(outPrep, visitor, key2[0], key2[1], light);
                            }
                            if (!IsomorphGlyphVertexCache.tryReplayArena(
                                    arena, i, visitor, token, 0, Font.DisplayMode.POLYGON_OFFSET, light, key2)) {
                                arena.loadTextPose(i, pose);
                                visitor.lightCoords = light;
                                visitor.displayMode = Font.DisplayMode.POLYGON_OFFSET;
                                IsomorphGlyphVertexCache.captureAndStore(res.prepared, visitor, key2[0], key2[1], light);
                            }
                        } else {
                            long token = res.token;
                            if (!dev.isomorph.mc.IsomorphLocalTextCache.tryReplayArena(
                                    arena, i, visitor, token, outline, Font.DisplayMode.NORMAL, light)) {
                                arena.loadTextPose(i, pose);
                                visitor.lightCoords = light;
                                visitor.displayMode = Font.DisplayMode.NORMAL;
                                Font.PreparedText outPrep = font.prepare8xTextOutline(str, x, y, outline);
                                dev.isomorph.mc.IsomorphLocalTextCache.captureAndStore(
                                        outPrep, visitor, token, outline, Font.DisplayMode.NORMAL);
                            }
                            if (!dev.isomorph.mc.IsomorphLocalTextCache.tryReplayArena(
                                    arena, i, visitor, token, 0, Font.DisplayMode.POLYGON_OFFSET, light)) {
                                arena.loadTextPose(i, pose);
                                visitor.lightCoords = light;
                                visitor.displayMode = Font.DisplayMode.POLYGON_OFFSET;
                                dev.isomorph.mc.IsomorphLocalTextCache.captureAndStore(
                                        res.prepared, visitor, token, 0, Font.DisplayMode.POLYGON_OFFSET);
                            }
                        }
                        continue;
                    }
                }

                arena.loadTextPose(i, pose);
                visitor.lightCoords = light;
                visitor.displayMode = mode;
                isomorph$renderTextDirect(font, visitor, str, x, y, color, shadow, bg, outline);
            }
            if (trackArena) {
                visitor.endArenaTrack();
                if (!visitor.arenaMultiRt && visitor.arenaSingleRt != null && visitor.arenaBulk != null) {
                    dev.isomorph.mc.IsomorphTextArenaCache.captureArena(
                            font, arena, visitor.arenaSingleRt, visitor.arenaBulk,
                            visitor.arenaStartPtr, visitor.arenaStartOff, visitor.arenaStartVerts);
                }
            }
        } finally {
            isomorph$visitor().resetBatchCache();
            arena.clearTexts();
        }
    }

    @Unique
    private void isomorph$renderVanillaSubmit(Font font, TextFeatureRenderer.Submit sub) {
        IsomorphSubmitArena.ReusableGlyphVisitor visitor = isomorph$visitor();
        visitor.resetBatchCache();
        visitor.pose.set(sub.pose());
        visitor.lightCoords = sub.lightCoords();
        visitor.displayMode = sub.displayMode();
        TextFeatureRenderer.Content content = sub.content();
        if (content instanceof TextFeatureRenderer.Content.Text t) {
            isomorph$renderTextDirect(
                    font, visitor, t.string(), t.x(), t.y(),
                    t.color(), t.dropShadow(), t.backgroundColor(), t.outlineColor());
        } else if (content instanceof TextFeatureRenderer.Content.StandaloneBackground bg) {
            visitor.acceptRenderable(
                    font.prepareBackground(bg.x0(), bg.y0(), bg.x1(), bg.y1(), bg.color()));
        }
    }

    @Unique
    private static void isomorph$renderTextDirect(
            Font font,
            IsomorphSubmitArena.ReusableGlyphVisitor visitor,
            FormattedCharSequence string,
            float x,
            float y,
            int color,
            boolean dropShadow,
            int backgroundColor,
            int outlineColor) {
        if (outlineColor == 0) {
            Font.PreparedText prepared = font.prepareText(
                    string, x, y, color, dropShadow, false, backgroundColor);
            prepared.visit(visitor);
        } else {
            Font.PreparedText outline = font.prepare8xTextOutline(string, x, y, outlineColor);
            Font.PreparedText body = font.prepareText(string, x, y, color, false, false, 0);
            visitor.displayMode = Font.DisplayMode.NORMAL;
            outline.visit(visitor);
            visitor.displayMode = Font.DisplayMode.POLYGON_OFFSET;
            body.visit(visitor);
        }
    }
}
