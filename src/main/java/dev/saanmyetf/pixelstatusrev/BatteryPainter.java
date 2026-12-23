package dev.saanmyetf.pixelstatusrev;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import static dev.saanmyetf.pixelstatusrev.BatteryVectors.*;

final class BatteryPainter {
    private static final int SAVER = 0xffffc917;
    private static final int LOW = 0xffff0e01;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static Glyph attribution(boolean charging, boolean saver, boolean protecting) {
        if (protecting) return DEFEND;
        return saver ? PLUS : charging ? BOLT : null;
    }

    boolean draw(Canvas canvas, float x, float y, float width, float height, int level,
            boolean charging, boolean saver, boolean protecting, int tint, int alpha, boolean rtl,
            boolean showPercentage) {
        if (canvas == null || !Float.isFinite(width) || !Float.isFinite(height) || width < 4 || height < 4)
            return false;
        if (alpha == 0) return true;
        boolean darkBackground = (StatusMetrics.monochrome(tint) & 0x00ffffff) != 0;
        boolean low = level >= 0 && level <= 15;
        boolean normalOnLight = !darkBackground && !charging && !saver && !low;
        int foreground = darkBackground ? Color.WHITE : Color.BLACK;
        int fill = saver ? SAVER : charging ? CHARGING_COLOR : low ? LOW : foreground;
        boolean digits = showPercentage || level < 0;
        float emptyAlpha = darkBackground ? (digits ? .55f : .45f) : (normalOnLight && digits ? .55f : .2f);
        float scale = Math.min(width / SLOT_WIDTH, height / BODY_HEIGHT);

        int saved = canvas.save();
        try {
            canvas.translate(x + (width - SLOT_WIDTH * scale) / 2, y + (height - BODY_HEIGHT * scale) / 2);
            canvas.scale(scale, scale);
            int body = canvas.save();
            if (rtl) canvas.translate(SIDE_WIDTH, 0);
            color(foreground, alpha, emptyAlpha);
            body(canvas);
            if (level > 0) {
                float boundary = (float) Math.ceil(BODY_WIDTH * Math.min(level, 100) / 100f);
                int clip = canvas.save();
                canvas.clipRect(rtl ? BODY_WIDTH - boundary : 0, 0,
                        rtl ? BODY_WIDTH : boundary, BODY_HEIGHT);
                color(fill, alpha, 1);
                body(canvas);
                canvas.restoreToCount(clip);
            }
            if (digits) {
                color(normalOnLight ? Color.WHITE : Color.BLACK, alpha, normalOnLight ? .9f : .75f);
                paintDigits(canvas, level);
            }
            canvas.restoreToCount(body);
            paintEnd(canvas, rtl, level, attribution(charging, saver, protecting),
                    fill, foreground, alpha, darkBackground ? .45f : .2f);
        } finally {
            canvas.restoreToCount(saved);
        }
        return true;
    }

    private void body(Canvas canvas) {
        canvas.drawRoundRect(0, 0, BODY_WIDTH, BODY_HEIGHT, BODY_RADIUS, BODY_RADIUS, ink);
    }

    private void color(int color, int alpha, float multiplier) {
        ink.setColor(color);
        ink.setAlpha(Math.round(alpha * multiplier));
    }

    private void paintDigits(Canvas canvas, int level) {
        if (level < 0) {
            glyph(canvas, QUESTION, (BODY_WIDTH - QUESTION.width()) / 2, 1);
            return;
        }
        if (level >= 100) {
            Glyph one = DIGITS[1], zero = DIGITS[0];
            float width = one.width() + 2 * zero.width() + 2 * GLYPH_SPACING;
            float scale = Math.min(1, (BODY_WIDTH - 3) / width);
            float x = (BODY_WIDTH - width * scale) / 2;
            glyph(canvas, one, x, scale);
            x += (one.width() + GLYPH_SPACING) * scale;
            glyph(canvas, zero, x, scale);
            glyph(canvas, zero, x + (zero.width() + GLYPH_SPACING) * scale, scale);
        } else if (level < 10) {
            Glyph digit = DIGITS[level];
            glyph(canvas, digit, (BODY_WIDTH - digit.width()) / 2, 1);
        } else {
            Glyph tens = DIGITS[level / 10], ones = DIGITS[level % 10];
            float x = (BODY_WIDTH - tens.width() - ones.width() - GLYPH_SPACING) / 2;
            glyph(canvas, tens, x, 1);
            glyph(canvas, ones, x + tens.width() + GLYPH_SPACING, 1);
        }
    }

    private void glyph(Canvas canvas, Glyph glyph, float x, float scale) {
        int saved = canvas.save();
        canvas.translate(x, (BODY_HEIGHT - glyph.height() * scale) / 2);
        canvas.scale(scale, scale);
        canvas.drawPath(glyph.path(), ink);
        canvas.restoreToCount(saved);
    }

    private void paintEnd(Canvas canvas, boolean rtl, int level, Glyph badge, int fill,
            int foreground, int alpha, float emptyAlpha) {
        if (badge != null) {
            color(foreground, alpha, 1);
            float side = rtl ? 0 : BODY_WIDTH;
            float x = side + (SIDE_WIDTH - badge.width() * ATTRIBUTION_SCALE) / 2;
            glyph(canvas, badge, x, ATTRIBUTION_SCALE);
        } else if (rtl) {
            color(level >= 100 ? fill : foreground, alpha, level >= 100 ? 1 : emptyAlpha);
            int saved = canvas.save();
            canvas.translate(SIDE_WIDTH - CAP_GAP, 0);
            canvas.scale(-1, 1);
            glyph(canvas, CAP, 0, 1);
            canvas.restoreToCount(saved);
        } else {
            color(level >= 100 ? fill : foreground, alpha, level >= 100 ? 1 : emptyAlpha);
            glyph(canvas, CAP, BODY_WIDTH + CAP_GAP, 1);
        }
    }
}
