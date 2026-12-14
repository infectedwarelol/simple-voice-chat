package de.maxhenkel.voicechat.voice.client.screenshare.capture;

import com.sun.jna.Function;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import de.maxhenkel.voicechat.screenshare.CursorCompositor;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

public class X11CaptureBackend implements CaptureBackend {

    private static final int Z_PIXMAP = 2;
    private static final NativeLong ALL_PLANES = new NativeLong(-1L);
    private static final int MONITOR_INFO_SIZE = 56;
    private static final int RED_MASK_RGB = 0xFF0000;

    private final XLib xLib;
    private final Pointer display;
    private final NativeLong root;
    private final Rectangle area;
    private final int[] pixels;
    private final XFixes xFixes;
    private int[] cursorPixels;

    public X11CaptureBackend(int displayIndex) throws CaptureException {
        xLib = XLib.load();
        display = xLib.XOpenDisplay(null);
        if (display == null) {
            throw new CaptureException("message.voicechat.screen_share.no_display");
        }
        root = xLib.XDefaultRootWindow(display);
        List<Rectangle> displays = readDisplays(xLib, display, root);
        if (displays.isEmpty()) {
            xLib.XCloseDisplay(display);
            throw new CaptureException("message.voicechat.screen_share.no_display");
        }
        area = displays.get(Math.clamp(displayIndex, 0, displays.size() - 1));
        pixels = new int[area.width * area.height];
        xFixes = loadXFixes();
        cursorPixels = new int[0];
    }

    private static XFixes loadXFixes() {
        try {
            return Native.load("libXfixes.so.3", XFixes.class);
        } catch (LinkageError e) {
            return null;
        }
    }

    private void drawCursor() {
        if (xFixes == null) {
            return;
        }
        Pointer cursor = xFixes.XFixesGetCursorImage(display);
        if (cursor == null) {
            return;
        }
        try {
            int cursorX = cursor.getShort(0L);
            int cursorY = cursor.getShort(2L);
            int width = cursor.getShort(4L) & 0xFFFF;
            int height = cursor.getShort(6L) & 0xFFFF;
            int hotspotX = cursor.getShort(8L) & 0xFFFF;
            int hotspotY = cursor.getShort(10L) & 0xFFFF;
            Pointer cursorData = cursor.getPointer(24L);
            if (cursorData == null || width <= 0 || height <= 0) {
                return;
            }
            int size = width * height;
            if (cursorPixels.length != size) {
                cursorPixels = new int[size];
            }
            for (int i = 0; i < size; i++) {
                cursorPixels[i] = (int) cursorData.getNativeLong((long) i * Native.LONG_SIZE).longValue();
            }
            CursorCompositor.blendPremultiplied(pixels, area.width, area.height, area.width, cursorPixels, width, height, cursorX - hotspotX - area.x, cursorY - hotspotY - area.y);
        } finally {
            xLib.XFree(cursor);
        }
    }

    public static List<Rectangle> getDisplayBounds() {
        try {
            XLib xLib = XLib.load();
            Pointer display = xLib.XOpenDisplay(null);
            if (display == null) {
                return List.of();
            }
            try {
                return readDisplays(xLib, display, xLib.XDefaultRootWindow(display));
            } finally {
                xLib.XCloseDisplay(display);
            }
        } catch (CaptureException | LinkageError e) {
            return List.of();
        }
    }

    private static List<Rectangle> readDisplays(XLib xLib, Pointer display, NativeLong root) {
        List<Rectangle> displays = new ArrayList<>();
        try {
            XRandr randr = Native.load("libXrandr.so.2", XRandr.class);
            IntByReference count = new IntByReference();
            Pointer monitors = randr.XRRGetMonitors(display, root, 1, count);
            if (monitors != null) {
                try {
                    for (int i = 0; i < count.getValue(); i++) {
                        long offset = (long) i * MONITOR_INFO_SIZE;
                        int x = monitors.getInt(offset + 20);
                        int y = monitors.getInt(offset + 24);
                        int width = monitors.getInt(offset + 28);
                        int height = monitors.getInt(offset + 32);
                        if (width > 0 && height > 0) {
                            displays.add(new Rectangle(x, y, width, height));
                        }
                    }
                } finally {
                    randr.XRRFreeMonitors(monitors);
                }
            }
        } catch (LinkageError ignored) {
        }
        if (displays.isEmpty()) {
            int screen = xLib.XDefaultScreen(display);
            displays.add(new Rectangle(0, 0, xLib.XDisplayWidth(display, screen), xLib.XDisplayHeight(display, screen)));
        }
        return displays;
    }

    @Override
    public RawFrame grab() throws CaptureException {
        Pointer image = xLib.XGetImage(display, root, area.x, area.y, area.width, area.height, ALL_PLANES, Z_PIXMAP);
        if (image == null) {
            throw new CaptureException("message.voicechat.screen_share.capture_failed", "XGetImage");
        }
        try {
            int width = image.getInt(0);
            int height = image.getInt(4);
            Pointer data = image.getPointer(16);
            int bytesPerLine = image.getInt(44);
            int bitsPerPixel = image.getInt(48);
            long redMask = image.getLong(56);
            if (bitsPerPixel != 32 || data == null || width != area.width || height != area.height) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "Unsupported X11 pixel format");
            }
            for (int y = 0; y < height; y++) {
                data.read((long) y * bytesPerLine, pixels, y * width, width);
            }
            if (redMask != RED_MASK_RGB) {
                PixelFormats.swapRedBlue(pixels);
            }
            drawCursor();
        } finally {
            Function.getFunction(image.getPointer(96)).invoke(int.class, new Object[]{image});
        }
        return new RawFrame(pixels, area.width, area.height, area.width);
    }

    @Override
    public void close() {
        xLib.XCloseDisplay(display);
    }

    interface XLib extends Library {

        static XLib load() throws CaptureException {
            try {
                return Native.load("libX11.so.6", XLib.class);
            } catch (LinkageError e) {
                throw new CaptureException("message.voicechat.screen_share.native_unavailable", "libX11");
            }
        }

        Pointer XOpenDisplay(String name);

        int XCloseDisplay(Pointer display);

        NativeLong XDefaultRootWindow(Pointer display);

        int XDefaultScreen(Pointer display);

        int XDisplayWidth(Pointer display, int screen);

        int XDisplayHeight(Pointer display, int screen);

        Pointer XGetImage(Pointer display, NativeLong drawable, int x, int y, int width, int height, NativeLong planeMask, int format);

        int XFree(Pointer data);
    }

    interface XFixes extends Library {

        Pointer XFixesGetCursorImage(Pointer display);
    }

    interface XRandr extends Library {

        Pointer XRRGetMonitors(Pointer display, NativeLong window, int getActive, IntByReference count);

        void XRRFreeMonitors(Pointer monitors);
    }

}
