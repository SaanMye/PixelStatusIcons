package dev.saanmyetf.pixelstatusrev;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import java.util.ArrayList;

final class ChargingChipArtwork {
    private static final String CHIP = StatusIconModule.SYSTEM_UI + ".statusbar.events.SamsungBatteryStatusChip";
    static final String NATIVE_KEY = "native_chip";
    static volatile String status = "aguardando";
    static volatile Boolean nativeOverride;
    private static final PathInterpolator EXPAND = new PathInterpolator(0f, 0f, 0f, 1f);
    private static final int SIDE_PADDING_DP = 10;
    private final StatusIconModule module;
    private final BatteryArtwork battery;

    ChargingChipArtwork(StatusIconModule module, BatteryArtwork battery) {
        this.module = module;
        this.battery = battery;
    }

    void install() throws ReflectiveOperationException {
        var type = module.type(CHIP);
        var background = StatusIconModule.field(type, "background");
        var container = StatusIconModule.field(type, "batteryChipContainer");
        var content = StatusIconModule.field(type, "batteryContent");
        var progress = StatusIconModule.field(type, "batteryLevelProgress");
        var progressBackground = StatusIconModule.field(type, "batteryLevelProgressBg");
        var setLevel = module.method(CHIP, "setBatteryLevel", int.class, int.class);
        var setDark = module.method(CHIP, "onDarkChanged", ArrayList.class, float.class, int.class);
        var start = module.method(StatusIconModule.SYSTEM_UI + ".statusbar.pipeline.shared.ui.composable.ChargingVIKt",
                "access$createMoveInAnimationForBattery", type, Rect.class);
        var detach = module.method(CHIP, "onDetachedFromWindow");
        // A One UI continua dona da entrada e saída do chip; a expansão Pixel roda em paralelo.
        module.hookSite(start, "charging-chip-enter", chain -> {
            Object animation = chain.proceed();
            FrameLayout touched = null;
            try {
                if (chain.getArg(0) instanceof View chip && background.get(chip) instanceof FrameLayout frame
                        && frame.getForeground() instanceof ChipFace face) {
                    Boolean stock = nativeOverride;
                    if (stock != null ? stock
                            : module.getRemotePreferences(StatusConfig.GROUP).getBoolean(NATIVE_KEY, false)) {
                        face.restore(frame);
                        status = "one-ui";
                    } else {
                        touched = frame;
                        face.activate(frame);
                        int length = module.option("chip_ms");
                        face.duration = length > 0 ? length : 500;
                        face.dark = module.option("chip_dark") == 1;
                        face.expand();
                        status = "pixel";
                    }
                } else status = "sem-face";
            } catch (RuntimeException error) {
                status = "erro:" + error.getClass().getSimpleName();
                // Uma falha no meio não pode deixar o conteúdo nativo escondido.
                if (touched != null && touched.getForeground() instanceof ChipFace face) face.restore(touched);
                module.warn("charging-chip-enter", error);
            }
            return animation;
        });
        module.hookSite(detach, "charging-chip-detach", chain -> {
            if (background.get(chain.getThisObject()) instanceof FrameLayout frame
                    && frame.getForeground() instanceof ChipFace face) face.restore(frame);
            return chain.proceed();
        });
        module.hookSite(setLevel, "charging-chip-level", chain -> {
            Object result = chain.proceed();
            Object chip = chain.getThisObject();
            if (!(background.get(chip) instanceof FrameLayout frame)) return result;
            int level = (int) chain.getArg(0);
            if (frame.getForeground() instanceof ChipFace face) {
                face.updatePercentage(level);
                return result;
            }
            if (frame.getForeground() != null || !(container.get(chip) instanceof View box)
                    || !(content.get(chip) instanceof View textAndIcon)
                    || !(progress.get(chip) instanceof View meter)
                    || !(progressBackground.get(chip) instanceof View meterBackground)) return result;
            var params = box.getLayoutParams();
            if (params == null) return result;
            float density = frame.getResources().getDisplayMetrics().density;
            int iconHeight = StatusMetrics.batteryHeight(params.height > 0 ? params.height : Math.round(22 * density), density);
            if (iconHeight <= 0) return result;
            ChipFace face = new ChipFace(level, iconHeight, density, module, battery, box, textAndIcon, meter, meterBackground);
            battery.track(face);
            frame.setForegroundGravity(Gravity.FILL);
            frame.setForeground(face);
            return result;
        });
        module.hookSite(setDark, "charging-chip-tint", chain -> {
            Object result = chain.proceed();
            if (background.get(chain.getThisObject()) instanceof FrameLayout frame
                    && frame.getForeground() instanceof ChipFace face && face.managed) face.reapply(frame);
            return result;
        });
    }

    static final class ChipFace extends Drawable {
        private final BatteryPainter painter = new BatteryPainter();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF capsule = new RectF();
        private final Path clip = new Path();
        private final int iconHeight;
        private final float density;
        private final StatusIconModule module;
        private final View box;
        private final BatteryArtwork battery;
        private ValueAnimator expansion;
        int duration = 500;
        boolean dark;
        private final View[] nativeContent;
        private final int[] visibility;
        private Drawable nativeBackground;
        private int level;
        private int alpha = 255;
        private int originalWidth;
        boolean managed;
        float widthProgress;
        float pillOpacity;
        float textOpacity;

        ChipFace(int level, int iconHeight, float density, StatusIconModule module, BatteryArtwork battery, View box,
                View... nativeContent) {
            this.battery = battery;
            this.level = Math.max(0, Math.min(100, level));
            this.iconHeight = iconHeight;
            this.density = density;
            this.module = module;
            this.box = box;
            this.nativeContent = nativeContent;
            visibility = new int[nativeContent.length];
        }

        void updatePercentage(int level) {
            if (level < 0 || level > 100 || this.level == level) return;
            this.level = level;
            invalidateSelf();
        }

        void expand() {
            if (expansion != null) expansion.cancel();
            expansion = ValueAnimator.ofFloat(0f, 30f);
            expansion.setDuration(duration);
            expansion.setInterpolator(new LinearInterpolator());
            expansion.addUpdateListener(animator -> {
                float step = (float) animator.getAnimatedValue();
                frame(EXPAND.getInterpolation(progress(step, 7, 23)), progress(step, 0, 5), progress(step, 10, 10));
            });
            expansion.start();
        }

        private static float progress(float step, int delay, int duration) {
            return Math.max(0f, Math.min(1f, (step - delay) / duration));
        }

        void activate(FrameLayout frame) {
            if (managed) return;
            managed = true;
            var params = box.getLayoutParams();
            originalWidth = params.width;
            params.width = Math.max(Math.round(56 * density),
                    StatusMetrics.batteryWidth(iconHeight) + Math.round(2 * SIDE_PADDING_DP * density));
            if (params.width != originalWidth) box.setLayoutParams(params);
            for (int i = 0; i < nativeContent.length; i++) {
                View child = nativeContent[i];
                visibility[i] = child.getVisibility();
                child.setVisibility(View.INVISIBLE);
            }
            reapply(frame);
        }

        void reapply(FrameLayout frame) {
            if (frame.getBackground() != null) {
                nativeBackground = frame.getBackground();
                frame.setBackground(null);
            }
        }

        void frame(float width, float pill, float text) {
            widthProgress = width;
            pillOpacity = pill;
            textOpacity = text;
            invalidateSelf();
        }

        void restore(FrameLayout frame) {
            if (!managed) return;
            managed = false;
            if (expansion != null) expansion.cancel();
            if (frame.getBackground() == null) frame.setBackground(nativeBackground);
            nativeBackground = null;
            for (int i = 0; i < nativeContent.length; i++) nativeContent[i].setVisibility(visibility[i]);
            var params = box.getLayoutParams();
            if (params != null && params.width != originalWidth) {
                params.width = originalWidth;
                box.setLayoutParams(params);
            }
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            if (!managed || pillOpacity <= 0f) return;
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float minWidth = Math.min(10f * density, bounds.width());
            float width = minWidth + (bounds.width() - minWidth) * widthProgress;
            float left = rtl ? bounds.left : bounds.right - width;
            capsule.set(left, bounds.top, left + width, bounds.bottom);
            float radius = bounds.height() / 2f;
            fill.setColor(dark ? 0xff162100 : box.getContext().getColor(android.R.color.system_accent1_800));
            fill.setAlpha(Math.round(alpha * pillOpacity));
            canvas.drawRoundRect(capsule, radius, radius, fill);
            if (textOpacity <= 0f) return;
            int save = canvas.save();
            clip.rewind();
            clip.addRoundRect(capsule, radius, radius, Path.Direction.CW);
            canvas.clipPath(clip);
            int h = Math.min(iconHeight, bounds.height());
            int w = StatusMetrics.batteryWidth(h);
            painter.draw(canvas, bounds.exactCenterX() - w / 2f, bounds.exactCenterY() - h / 2f,
                    w, h, level, battery.charging(), battery.saver(), battery.protection(), Color.WHITE, Math.round(alpha * textOpacity), rtl,
                    !module.config().hidePercent());
            canvas.restoreToCount(save);
        }

        @Override public void setAlpha(int alpha) {
            if (this.alpha == alpha) return;
            this.alpha = alpha;
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
