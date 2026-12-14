package de.maxhenkel.voicechat.screenshare;

public class FrameScaler {

    private int[] output;
    private int[] columnStarts;
    private int[] columnEnds;
    private int preparedCropWidth;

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
            int firstRow = (int) (((long) targetY * 4L + 1L) * cropHeight / (targetHeight * 4L));
            int secondRow = Math.min(cropHeight - 1, (int) (((long) targetY * 4L + 3L) * cropHeight / (targetHeight * 4L)));
            int firstOffset = (cropY + firstRow) * sourceStride + cropX;
            int secondOffset = (cropY + secondRow) * sourceStride + cropX;
            int outputOffset = targetY * targetWidth;
            for (int targetX = 0; targetX < targetWidth; targetX++) {
                int left = columnStarts[targetX];
                int right = columnEnds[targetX];
                int topLeft = source[firstOffset + left];
                int topRight = source[firstOffset + right];
                int bottomLeft = source[secondOffset + left];
                int bottomRight = source[secondOffset + right];
                int red = ((topLeft >> 16) & 0xFF) + ((topRight >> 16) & 0xFF) + ((bottomLeft >> 16) & 0xFF) + ((bottomRight >> 16) & 0xFF);
                int green = ((topLeft >> 8) & 0xFF) + ((topRight >> 8) & 0xFF) + ((bottomLeft >> 8) & 0xFF) + ((bottomRight >> 8) & 0xFF);
                int blue = (topLeft & 0xFF) + (topRight & 0xFF) + (bottomLeft & 0xFF) + (bottomRight & 0xFF);
                output[outputOffset + targetX] = 0xFF000000 | (red >> 2) << 16 | (green >> 2) << 8 | (blue >> 2);
            }
        }
        return output;
    }

    private void prepareColumns(int cropWidth, int targetWidth) {
        if (columnStarts == null || columnStarts.length != targetWidth || preparedCropWidth != cropWidth) {
            columnStarts = new int[targetWidth];
            columnEnds = new int[targetWidth];
            preparedCropWidth = cropWidth;
            for (int targetX = 0; targetX < targetWidth; targetX++) {
                columnStarts[targetX] = (int) (((long) targetX * 4L + 1L) * cropWidth / (targetWidth * 4L));
                columnEnds[targetX] = Math.min(cropWidth - 1, (int) (((long) targetX * 4L + 3L) * cropWidth / (targetWidth * 4L)));
            }
        }
    }

    public static int[] fitSize(int width, int height, int maxWidth, int maxHeight, double scaleFactor) {
        double scale = Math.min(1D, Math.min((double) maxWidth / width, (double) maxHeight / height)) * Math.clamp(scaleFactor, 0.1D, 1D);
        return new int[]{Math.max(1, (int) Math.round(width * scale)), Math.max(1, (int) Math.round(height * scale))};
    }

}
