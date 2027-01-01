package arsenic.utils.font;

import java.awt.Shape;
import java.awt.geom.PathIterator;

/**
 * Turns an outline into how much of each pixel it covers, 0 to 255, by adding up exact areas. Java2D can fill
 * shapes too, but takes about a third of a millisecond for a single letter: opening a menu would hitch.
 * <p>
 * Every edge adds the area to its right within its pixel row; a running sum along the row then gives the
 * coverage, as edges going up and down cancel out past the shape.
 */
final class Coverage {

    private final int width, height, stride;
    private final float[] cells;

    private Coverage(int width, int height) {
        this.width = width;
        this.height = height;
        this.stride = width + 2;
        this.cells = new float[stride * height];
    }

    /** @param dx moved right by this much, and dy down, before filling; the moved shape must fit the size */
    static byte[] fill(Shape shape, double dx, double dy, int width, int height) {
        Coverage coverage = new Coverage(width, height);
        double[] p = new double[6];
        double startX = 0, startY = 0, x = 0, y = 0;
        for (PathIterator it = shape.getPathIterator(null, 0.03); !it.isDone(); it.next()) {
            int type = it.currentSegment(p);
            if (type == PathIterator.SEG_LINETO) {
                double nextX = p[0] + dx, nextY = p[1] + dy;
                coverage.edge((float) x, (float) y, (float) nextX, (float) nextY);
                x = nextX;
                y = nextY;
                continue;
            }
            // closing, or starting the next part with this one left open
            coverage.edge((float) x, (float) y, (float) startX, (float) startY);
            if (type == PathIterator.SEG_MOVETO) {
                startX = p[0] + dx;
                startY = p[1] + dy;
            }
            x = startX;
            y = startY;
        }
        coverage.edge((float) x, (float) y, (float) startX, (float) startY);
        return coverage.sum();
    }

    private void edge(float x0, float y0, float x1, float y1) {
        if (y0 == y1)
            return;
        float direction = 1;
        if (y0 > y1) {
            direction = -1;
            float t = x0;
            x0 = x1;
            x1 = t;
            t = y0;
            y0 = y1;
            y1 = t;
        }
        float slope = (x1 - x0) / (y1 - y0);
        int lastRow = Math.min(height, (int) Math.ceil(y1));
        for (int row = Math.max(0, (int) y0); row < lastRow; row++) {
            float top = Math.max(row, y0), bottom = Math.min(row + 1, y1);
            float a = clamp(x0 + (top - y0) * slope), b = clamp(x0 + (bottom - y0) * slope);
            span(row * stride, Math.min(a, b), Math.max(a, b), (bottom - top) * direction);
        }
    }

    private float clamp(float x) {
        return Math.max(0, Math.min(width, x));
    }

    /** An edge crossing one row from left to right, with the height it climbs there spread evenly along it. */
    private void span(int row, float left, float right, float rise) {
        int first = (int) left;
        if (right <= first + 1) {
            float covered = first + 1 - (left + right) / 2;
            cells[row + first] += rise * covered;
            cells[row + first + 1] += rise * (1 - covered);
            return;
        }
        float perPixel = rise / (right - left);
        for (int column = first; column < right; column++) {
            float from = Math.max(left, column), to = Math.min(right, column + 1);
            float part = (to - from) * perPixel, covered = column + 1 - (from + to) / 2;
            cells[row + column] += part * covered;
            cells[row + column + 1] += part * (1 - covered);
        }
    }

    private byte[] sum() {
        byte[] out = new byte[width * height];
        for (int row = 0; row < height; row++) {
            float sum = 0;
            for (int column = 0; column < width; column++) {
                sum += cells[row * stride + column];
                out[row * width + column] = (byte) (int) (Math.min(1, Math.abs(sum)) * 255 + 0.5f);
            }
        }
        return out;
    }
}
