package de.maxhenkel.voicechat.screenshare;

public class FrameScaler {

    private int[] output;
    private int[] columnStarts;
    private int[] columnEnds;

    public int[] scale(int[] source, int sourceStride, int cropX, int cropY, int cropWidth, int cropHeight, int targetWidth, int targetHeight) {
        if (cropWidth <= 0 || cropHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) {
            throw new IllegalArgumentException("Invalid scale dimensions");
        }
        if (cropX < 0 || cropY < 0 || (long) (cropY + cropHeight - 1) * sourceStride + cropX + cropWidth > source.length) {
            throw new IllegalArgumentException("Crop outside of source");
        }
        int size = targetWidth * targetHeight;
        if (output == null || output.length != size) {
            output = new int[size];
        }
        if (targetWidth == cropWidth && targetHeight == cropHeight) {
            for (int y = 0; y < cropHeight; y++) {
                System.arraycopy(source, (cropY + y) * sourceStride + cropX, output, y * targetWidth, cropWidth);
            }
            return output;
        }
        prepareColumns(cropWidth, targetWidth);
        for (int targetY = 0; targetY < targetHeight; targetY++) {
            int startY = (int) ((long) targetY * cropHeight / targetHeight);
            int endY = Math.max(startY + 1, (int) ((long) (targetY + 1) * cropHeight / targetHeight));
            for (int targetX = 0; targetX < targetWidth; targetX++) {
                int startX = columnStarts[targetX];
                int endX = columnEnds[targetX];
                long red = 0L;
                long green = 0L;
                long blue = 0L;
                for (int y = startY; y < endY; y++) {
                    int rowOffset = (cropY + y) * sourceStride + cropX;
                    for (int x = startX; x < endX; x++) {
                        int pixel = source[rowOffset + x];
                        red += (pixel >> 16) & 0xFF;
                        green += (pixel >> 8) & 0xFF;
                        blue += pixel & 0xFF;
                    }
                }
                long count = (long) (endX - startX) * (endY - startY);
                output[targetY * targetWidth + targetX] = 0xFF000000 | (int) (red / count) << 16 | (int) (green / count) << 8 | (int) (blue / count);
            }
        }
        return output;
    }

    private void prepareColumns(int cropWidth, int targetWidth) {
        if (columnStarts == null || columnStarts.length != targetWidth) {
            columnStarts = new int[targetWidth];
            columnEnds = new int[targetWidth];
        }
        for (int targetX = 0; targetX < targetWidth; targetX++) {
            int startX = (int) ((long) targetX * cropWidth / targetWidth);
            columnStarts[targetX] = startX;
            columnEnds[targetX] = Math.max(startX + 1, (int) ((long) (targetX + 1) * cropWidth / targetWidth));
        }
    }

    public static int[] fitSize(int width, int height, int maxWidth, int maxHeight, double scaleFactor) {
        double scale = Math.min(1D, Math.min((double) maxWidth / width, (double) maxHeight / height)) * Math.clamp(scaleFactor, 0.1D, 1D);
        return new int[]{Math.max(1, (int) Math.round(width * scale)), Math.max(1, (int) Math.round(height * scale))};
    }

}
