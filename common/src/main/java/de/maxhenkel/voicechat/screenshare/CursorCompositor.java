package de.maxhenkel.voicechat.screenshare;

public final class CursorCompositor {

    private CursorCompositor() {
    }

    public static void blendPremultiplied(int[] frame, int frameWidth, int frameHeight, int frameStride, int[] cursor, int cursorWidth, int cursorHeight, int x, int y) {
        if (cursorWidth <= 0 || cursorHeight <= 0 || cursor.length < cursorWidth * cursorHeight) {
            return;
        }
        int startX = Math.max(0, x);
        int startY = Math.max(0, y);
        int endX = Math.min(frameWidth, x + cursorWidth);
        int endY = Math.min(frameHeight, y + cursorHeight);
        for (int frameY = startY; frameY < endY; frameY++) {
            int cursorRow = (frameY - y) * cursorWidth;
            int frameRow = frameY * frameStride;
            for (int frameX = startX; frameX < endX; frameX++) {
                int source = cursor[cursorRow + frameX - x];
                int alpha = source >>> 24;
                if (alpha == 0) {
                    continue;
                }
                int index = frameRow + frameX;
                if (alpha == 0xFF) {
                    frame[index] = source;
                    continue;
                }
                int destination = frame[index];
                int inverse = 0xFF - alpha;
                int red = Math.min(0xFF, ((source >> 16) & 0xFF) + ((destination >> 16) & 0xFF) * inverse / 0xFF);
                int green = Math.min(0xFF, ((source >> 8) & 0xFF) + ((destination >> 8) & 0xFF) * inverse / 0xFF);
                int blue = Math.min(0xFF, (source & 0xFF) + (destination & 0xFF) * inverse / 0xFF);
                frame[index] = 0xFF000000 | red << 16 | green << 8 | blue;
            }
        }
    }

}
