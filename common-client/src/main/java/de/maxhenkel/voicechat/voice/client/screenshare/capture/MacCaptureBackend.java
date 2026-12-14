package de.maxhenkel.voicechat.voice.client.screenshare.capture;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.ptr.IntByReference;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

public class MacCaptureBackend implements CaptureBackend {

    private static final int MAX_DISPLAYS = 16;
    private static final int BYTE_ORDER_MASK = 0x7000;
    private static final int BYTE_ORDER_32_LITTLE = 0x2000;

    private final CoreGraphics coreGraphics;
    private final CoreFoundation coreFoundation;
    private final int displayId;
    private int[] pixels;

    public MacCaptureBackend(int displayIndex) throws CaptureException {
        try {
            coreGraphics = Native.load("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", CoreGraphics.class);
            coreFoundation = Native.load("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", CoreFoundation.class);
        } catch (LinkageError e) {
            throw new CaptureException("message.voicechat.screen_share.native_unavailable", "CoreGraphics");
        }
        int[] displays = readDisplayIds(coreGraphics);
        if (displays.length == 0) {
            throw new CaptureException("message.voicechat.screen_share.no_display");
        }
        displayId = displays[Math.clamp(displayIndex, 0, displays.length - 1)];
        try {
            if (coreGraphics.CGPreflightScreenCaptureAccess() == 0 && coreGraphics.CGRequestScreenCaptureAccess() == 0) {
                throw new CaptureException("message.voicechat.screen_share.macos_permission");
            }
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    public static List<Rectangle> getDisplayBounds() {
        List<Rectangle> bounds = new ArrayList<>();
        try {
            CoreGraphics coreGraphics = Native.load("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", CoreGraphics.class);
            for (int id : readDisplayIds(coreGraphics)) {
                CGRect rect = coreGraphics.CGDisplayBounds(id);
                bounds.add(new Rectangle((int) rect.x, (int) rect.y, (int) rect.width, (int) rect.height));
            }
        } catch (LinkageError ignored) {
        }
        return bounds;
    }

    private static int[] readDisplayIds(CoreGraphics coreGraphics) {
        int[] ids = new int[MAX_DISPLAYS];
        IntByReference count = new IntByReference();
        if (coreGraphics.CGGetActiveDisplayList(MAX_DISPLAYS, ids, count) != 0) {
            return new int[0];
        }
        int[] result = new int[Math.clamp(count.getValue(), 0, MAX_DISPLAYS)];
        System.arraycopy(ids, 0, result, 0, result.length);
        return result;
    }

    @Override
    public RawFrame grab() throws CaptureException {
        Pointer image;
        try {
            image = coreGraphics.CGDisplayCreateImage(displayId);
        } catch (UnsatisfiedLinkError e) {
            throw new CaptureException("message.voicechat.screen_share.native_unavailable", "CGDisplayCreateImage");
        }
        if (image == null) {
            throw new CaptureException("message.voicechat.screen_share.macos_permission");
        }
        try {
            int width = coreGraphics.CGImageGetWidth(image).intValue();
            int height = coreGraphics.CGImageGetHeight(image).intValue();
            int bytesPerRow = coreGraphics.CGImageGetBytesPerRow(image).intValue();
            int bitsPerPixel = coreGraphics.CGImageGetBitsPerPixel(image).intValue();
            int bitmapInfo = coreGraphics.CGImageGetBitmapInfo(image);
            if (bitsPerPixel != 32 || width <= 0 || height <= 0) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "Unsupported macOS pixel format");
            }
            Pointer data = coreGraphics.CGDataProviderCopyData(coreGraphics.CGImageGetDataProvider(image));
            if (data == null) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "CGDataProviderCopyData");
            }
            try {
                Pointer bytes = coreFoundation.CFDataGetBytePtr(data);
                if (pixels == null || pixels.length != width * height) {
                    pixels = new int[width * height];
                }
                for (int y = 0; y < height; y++) {
                    bytes.read((long) y * bytesPerRow, pixels, y * width, width);
                }
            } finally {
                coreFoundation.CFRelease(data);
            }
            if ((bitmapInfo & BYTE_ORDER_MASK) != BYTE_ORDER_32_LITTLE) {
                for (int i = 0; i < pixels.length; i++) {
                    pixels[i] = Integer.reverseBytes(pixels[i]);
                }
            }
            return new RawFrame(pixels, width, height, width);
        } finally {
            coreGraphics.CGImageRelease(image);
        }
    }

    @Override
    public void close() {

    }

    @Structure.FieldOrder({"x", "y", "width", "height"})
    public static class CGRect extends Structure implements Structure.ByValue {
        public double x;
        public double y;
        public double width;
        public double height;
    }

    interface CoreGraphics extends Library {

        int CGGetActiveDisplayList(int maxDisplays, int[] displays, IntByReference count);

        CGRect CGDisplayBounds(int display);

        Pointer CGDisplayCreateImage(int display);

        NativeLong CGImageGetWidth(Pointer image);

        NativeLong CGImageGetHeight(Pointer image);

        NativeLong CGImageGetBytesPerRow(Pointer image);

        NativeLong CGImageGetBitsPerPixel(Pointer image);

        int CGImageGetBitmapInfo(Pointer image);

        Pointer CGImageGetDataProvider(Pointer image);

        Pointer CGDataProviderCopyData(Pointer provider);

        void CGImageRelease(Pointer image);

        byte CGPreflightScreenCaptureAccess();

        byte CGRequestScreenCaptureAccess();
    }

    interface CoreFoundation extends Library {

        Pointer CFDataGetBytePtr(Pointer data);

        void CFRelease(Pointer object);
    }

}
