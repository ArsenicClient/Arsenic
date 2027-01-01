package arsenic.utils.font;

/** Where GUI units land on screen under the current matrices, and back again. */
final class TextTransform {

    /** Pixels per GUI unit along the text. */
    final float pixelsPerUnit;
    /** Upright 2D text at one scale, which can be placed exactly on the pixel grid. */
    final boolean snap;
    /** +1 when growing units move right / down on screen, -1 when the projection flips that axis. */
    final int directionX, directionY;
    private final float[] rx, ry, rw;
    private final float width, height;

    /** Rows 0, 1 and 3 of projection x modelview, and the size of the window in pixels. */
    TextTransform(float[] rx, float[] ry, float[] rw, int width, int height) {
        this.rx = rx;
        this.ry = ry;
        this.rw = rw;
        this.width = width;
        this.height = height;
        float w = Math.abs(rw[3]) < 1e-6f ? 1f : rw[3];
        // only plain 2D transforms (no rotation, no perspective) can be snapped exactly
        boolean flat = Math.abs(rw[0]) < 1e-6f && Math.abs(rw[1]) < 1e-6f && Math.abs(w - 1f) < 1e-4f
                && Math.abs(rx[1]) < 1e-6f && Math.abs(ry[0]) < 1e-6f && Math.abs(rx[0]) > 1e-6f && Math.abs(ry[1]) > 1e-6f;
        float sx = (float) Math.hypot(rx[0], ry[0]) * width / 2f / Math.abs(w);
        float sy = (float) Math.hypot(rx[1], ry[1]) * height / 2f / Math.abs(w);
        this.pixelsPerUnit = Math.max(0.01f, sx);
        // glyphs drawn one texel to one pixel can't be stretched one way
        this.snap = flat && Math.abs(sx - sy) < 0.03f * sx;
        this.directionX = rx[0] < 0 ? -1 : 1;
        this.directionY = ry[1] > 0 ? -1 : 1;
    }

    /**
     * False when a string's box, with a generous margin for glyph overhang, lies wholly outside one side of
     * the view. The test is done in clip space against each plane, so it holds for points behind the camera.
     */
    boolean mayShow(float x, float y, float textWidth, float textHeight) {
        float margin = textHeight * 2f;
        float x0 = x - margin, x1 = x + textWidth + margin, y0 = y - margin, y1 = y + textHeight + margin;
        int behind = 0, left = 0, right = 0, below = 0, above = 0;
        for (int corner = 0; corner < 4; corner++) {
            float px = (corner & 1) == 0 ? x0 : x1, py = (corner & 2) == 0 ? y0 : y1;
            float cx = rx[0] * px + rx[1] * py + rx[3];
            float cy = ry[0] * px + ry[1] * py + ry[3];
            float cw = rw[0] * px + rw[1] * py + rw[3];
            if (cw <= 0f)
                behind++;
            if (cx < -cw)
                left++;
            if (cx > cw)
                right++;
            if (cy < -cw)
                below++;
            if (cy > cw)
                above++;
        }
        return behind < 4 && left < 4 && right < 4 && below < 4 && above < 4;
    }

    // Pixels count from the top left corner of the window. Only meaningful when snap is true.

    float toPixelX(float x) {
        return (rx[0] * x + rx[3] + 1f) / 2f * width;
    }

    float toPixelY(float y) {
        return (1f - (ry[1] * y + ry[3])) / 2f * height;
    }

    float fromPixelX(float pixel) {
        return ((pixel * 2f / width - 1f) - rx[3]) / rx[0];
    }

    float fromPixelY(float pixel) {
        return ((1f - pixel * 2f / height) - ry[3]) / ry[1];
    }
}
