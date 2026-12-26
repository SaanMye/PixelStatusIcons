package dev.saanmyetf.pixelstatusrev;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;

final class SizedArtwork extends DrawableWrapper {
    private final int width;
    private final int height;

    SizedArtwork(Drawable artwork, int width, int height) {
        super(artwork);
        this.width = width;
        this.height = height;
    }

    @Override public void setTintList(ColorStateList tint) {
        if (tint == null) {
            super.setTintList(null);
            return;
        }
        int color = tint.getDefaultColor();
        int adjusted = StatusMetrics.onLightBackground(color);
        super.setTintList(adjusted == color ? tint : ColorStateList.valueOf(adjusted));
    }

    @Override public int getIntrinsicWidth() { return width; }
    @Override public int getIntrinsicHeight() { return height; }
}
