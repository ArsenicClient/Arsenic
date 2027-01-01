package arsenic.utils.font;

import java.util.Arrays;

/**
 * A string with its formatting codes read and every character placed. Working this out is the slow part of
 * measuring and drawing text, and most strings are the same from one frame to the next, so it is done once.
 */
final class TextLayout {

    static final char FORMAT = '\247';
    static final int BOLD = 1, ITALIC = 2, OBFUSCATED = 4, STRIKE = 8, UNDERLINE = 16;
    /** The colour of a character no code has coloured: the one the string is drawn with. */
    static final byte OWN_COLOUR = -1;
    private static final String CODES = "0123456789abcdefklmnor";

    int count;
    int[] codePoints;
    /** Pen position of each character in GUI units, and one more for the end of the string. */
    float[] x;
    byte[] styles;
    byte[] colours;
    float width;
    /** True when some character is underlined or struck through. */
    boolean lined;

    TextLayout(String text, FontFace face) {
        int length = text.length();
        codePoints = new int[length];
        styles = new byte[length];
        colours = new byte[length];
        x = new float[length + 1];

        int style = 0;
        byte colour = OWN_COLOUR;
        float pen = 0;
        for (int i = 0; i < length; ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (c == FORMAT) {
                if (i >= length)
                    break;
                int code = CODES.indexOf(Character.toLowerCase(text.charAt(i++)));
                if (code < 16) {
                    // a colour also ends any style before it; an unknown code counts as white, as in vanilla
                    colour = (byte) (code < 0 ? 15 : code);
                    style = 0;
                } else if (code == 16)
                    style |= OBFUSCATED;
                else if (code == 17)
                    style |= BOLD;
                else if (code == 18)
                    style |= STRIKE;
                else if (code == 19)
                    style |= UNDERLINE;
                else if (code == 20)
                    style |= ITALIC;
                else {
                    colour = OWN_COLOUR;
                    style = 0;
                }
                continue;
            }
            if (!visible(c))
                continue;
            boolean bold = (style & BOLD) != 0;
            if (count > 0 && ((styles[count - 1] ^ style) & (BOLD | ITALIC)) == 0)
                pen += face.kerning(codePoints[count - 1], c, bold);
            codePoints[count] = c;
            styles[count] = (byte) style;
            colours[count] = colour;
            x[count++] = pen;
            pen += face.advance(c, bold);
            lined |= (style & (STRIKE | UNDERLINE)) != 0;
        }
        x[count] = width = pen;
        if (count < length) {
            codePoints = Arrays.copyOf(codePoints, count);
            styles = Arrays.copyOf(styles, count);
            colours = Arrays.copyOf(colours, count);
            x = Arrays.copyOf(x, count + 1);
        }
    }

    /** False for control characters, halves of broken surrogate pairs, and marks that only steer other text. */
    private static boolean visible(int c) {
        return c >= 32 && (c < 127 || c > 159) && (c < 0xD800 || c > 0xDFFF)
                && (c < 0x200B || c > 0x200F) && (c < 0x202A || c > 0x202E) && (c < 0x2060 || c > 0x206F)
                && (c < 0xFE00 || c > 0xFE0F) && c != 0xFEFF && c != 0xAD;
    }
}
