package de.maxhenkel.voicechat.voice.client.screenshare.capture;

import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.PointerByReference;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

public class PortalCaptureBackend implements CaptureBackend {

    private static final String PORTAL_BUS_NAME = "org.freedesktop.portal.Desktop";
    private static final String PORTAL_PATH = "/org/freedesktop/portal/desktop";
    private static final String SCREEN_CAST_INTERFACE = "org.freedesktop.portal.ScreenCast";
    private static final int SESSION_BUS = 2;
    private static final int SOURCE_MONITOR = 1;
    private static final int SOURCE_WINDOW = 2;
    private static final int CURSOR_EMBEDDED = 2;
    private static final int CURSOR_HIDDEN = 1;
    private static final long REQUEST_TIMEOUT_MILLIS = 300_000L;
    private static final long FIRST_FRAME_TIMEOUT_MILLIS = 5_000L;
    private static final long POLL_INTERVAL_MILLIS = 20L;

    private static final int SPA_TYPE_ID = 3;
    private static final int SPA_TYPE_INT = 4;
    private static final int SPA_TYPE_RECTANGLE = 10;
    private static final int SPA_TYPE_FRACTION = 11;
    private static final int SPA_TYPE_OBJECT = 15;
    private static final int SPA_TYPE_CHOICE = 19;
    private static final int SPA_TYPE_OBJECT_FORMAT = 0x40003;
    private static final int SPA_TYPE_OBJECT_PARAM_BUFFERS = 0x40004;
    private static final int SPA_PARAM_ENUM_FORMAT = 3;
    private static final int SPA_PARAM_FORMAT = 4;
    private static final int SPA_PARAM_BUFFERS = 5;
    private static final int SPA_FORMAT_MEDIA_TYPE = 1;
    private static final int SPA_FORMAT_MEDIA_SUBTYPE = 2;
    private static final int SPA_FORMAT_VIDEO_FORMAT = 0x20001;
    private static final int SPA_FORMAT_VIDEO_SIZE = 0x20003;
    private static final int SPA_FORMAT_VIDEO_FRAMERATE = 0x20004;
    private static final int SPA_PARAM_BUFFERS_DATA_TYPE = 6;
    private static final int SPA_MEDIA_TYPE_VIDEO = 2;
    private static final int SPA_MEDIA_SUBTYPE_RAW = 1;
    private static final int SPA_CHOICE_RANGE = 1;
    private static final int SPA_CHOICE_ENUM = 3;
    private static final int SPA_CHOICE_FLAGS = 4;
    private static final int SPA_DATA_MEM_PTR = 1;
    private static final int SPA_DATA_MEM_FD = 2;
    private static final int SPA_CHUNK_FLAG_CORRUPTED = 1;
    private static final int VIDEO_FORMAT_RGBX = 7;
    private static final int VIDEO_FORMAT_BGRX = 8;
    private static final int VIDEO_FORMAT_RGBA = 11;
    private static final int VIDEO_FORMAT_BGRA = 12;
    private static final int PW_DIRECTION_INPUT = 0;
    private static final int PW_STREAM_FLAG_AUTOCONNECT = 1;
    private static final int PW_STREAM_FLAG_MAP_BUFFERS = 1 << 2;
    private static final int PW_STREAM_STATE_ERROR = -1;
    private static final int PW_STREAM_STATE_UNCONNECTED = 0;
    private static final int PW_STREAM_STATE_STREAMING = 3;
    private static final int PW_VERSION_STREAM_EVENTS = 2;
    private static final int STREAM_EVENT_COUNT = 11;
    private static final int STREAM_EVENT_STATE_CHANGED = 1;
    private static final int STREAM_EVENT_PARAM_CHANGED = 4;
    private static final int STREAM_EVENT_PROCESS = 7;
    private static final int SPA_HOOK_SIZE = 64;

    private final Gio gio;
    private final PipeWire pipeWire;
    private final Pointer connection;
    private final String sessionHandle;
    private final Object frameLock;
    private final Memory hook;
    private final Memory events;
    private final StateChangedCallback stateChangedCallback;
    private final ParamChangedCallback paramChangedCallback;
    private final ProcessCallback processCallback;
    private Pointer threadLoop;
    private Pointer context;
    private Pointer core;
    private Pointer stream;
    private volatile int videoFormat;
    private volatile int videoWidth;
    private volatile int videoHeight;
    private volatile String streamError;
    private volatile boolean streamEnded;
    private int[] latestFrame;
    private int latestWidth;
    private int latestHeight;
    private long latestFrameNumber;
    private int[] outputFrame;
    private int outputWidth;
    private int outputHeight;
    private int[] writeFrame;
    private boolean freshFrame;

    public PortalCaptureBackend(boolean window, BooleanSupplier cancelled) throws CaptureException {
        try {
            gio = Native.load("libgio-2.0.so.0", Gio.class);
            pipeWire = Native.load("libpipewire-0.3.so.0", PipeWire.class);
        } catch (LinkageError e) {
            throw new CaptureException("message.voicechat.screen_share.native_unavailable", "libgio-2.0 / libpipewire-0.3");
        }
        frameLock = new Object();
        hook = new Memory(SPA_HOOK_SIZE);
        hook.clear();
        events = new Memory(8L + STREAM_EVENT_COUNT * (long) Native.POINTER_SIZE);
        events.clear();
        stateChangedCallback = this::onStateChanged;
        paramChangedCallback = this::onParamChanged;
        processCallback = data -> onProcess();

        PointerByReference error = new PointerByReference();
        connection = gio.g_bus_get_sync(SESSION_BUS, null, error);
        if (connection == null) {
            throw new CaptureException("message.voicechat.screen_share.portal_failed", takeError(error));
        }
        Pointer mainContext = gio.g_main_context_new();
        gio.g_main_context_push_thread_default(mainContext);
        String createdSession = null;
        try {
            String sender = gio.g_dbus_connection_get_unique_name(connection).substring(1).replace('.', '_');
            PortalResponse created = request(sender, mainContext, cancelled, "CreateSession", handleToken -> "({'handle_token': <'" + handleToken + "'>, 'session_handle_token': <'" + token() + "'>},)");
            Pointer sessionValue = created.lookup(gio, "session_handle");
            if (sessionValue == null) {
                created.close(gio);
                throw new CaptureException("message.voicechat.screen_share.portal_failed", "CreateSession");
            }
            createdSession = gio.g_variant_get_string(sessionValue, null);
            gio.g_variant_unref(sessionValue);
            created.close(gio);

            int cursorMode = (readUintProperty("AvailableCursorModes") & CURSOR_EMBEDDED) != 0 ? CURSOR_EMBEDDED : CURSOR_HIDDEN;
            String session = createdSession;
            int sourceType = window ? SOURCE_WINDOW : SOURCE_MONITOR;
            request(sender, mainContext, cancelled, "SelectSources", handleToken -> "(objectpath '" + session + "', {'handle_token': <'" + handleToken + "'>, 'types': <uint32 " + sourceType + ">, 'multiple': <false>, 'cursor_mode': <uint32 " + cursorMode + ">})").close(gio);

            PortalResponse started = request(sender, mainContext, cancelled, "Start", handleToken -> "(objectpath '" + session + "', '', {'handle_token': <'" + handleToken + "'>})");
            int nodeId;
            try {
                nodeId = readNodeId(started);
            } finally {
                started.close(gio);
            }
            int fd = openPipeWireRemote(createdSession);
            startStream(fd, nodeId);
        } catch (CaptureException e) {
            closeSession(createdSession);
            closeStream();
            gio.g_object_unref(connection);
            throw e;
        } finally {
            gio.g_main_context_pop_thread_default(mainContext);
            gio.g_main_context_unref(mainContext);
        }
        sessionHandle = createdSession;
    }

    public static boolean isWaylandSession() {
        return "wayland".equalsIgnoreCase(System.getenv("XDG_SESSION_TYPE")) || System.getenv("WAYLAND_DISPLAY") != null;
    }

    private static String token() {
        return "svc" + UUID.randomUUID().toString().replace("-", "");
    }

    private PortalResponse request(String sender, Pointer mainContext, BooleanSupplier cancelled, String method, Function<String, String> parametersForToken) throws CaptureException {
        String handleToken = token();
        String parameters = parametersForToken.apply(handleToken);
        String requestPath = PORTAL_PATH + "/request/" + sender + "/" + handleToken;
        PortalResponse response = new PortalResponse();
        SignalCallback callback = (conn, signalSender, path, iface, signal, params, userData) -> {
            Pointer codeValue = gio.g_variant_get_child_value(params, new NativeLong(0L));
            response.code = gio.g_variant_get_uint32(codeValue);
            gio.g_variant_unref(codeValue);
            response.results = gio.g_variant_get_child_value(params, new NativeLong(1L));
            response.received = true;
        };
        int subscription = gio.g_dbus_connection_signal_subscribe(connection, PORTAL_BUS_NAME, "org.freedesktop.portal.Request", "Response", requestPath, null, 0, callback, null, null);
        try {
            PointerByReference error = new PointerByReference();
            Pointer reply = gio.g_dbus_connection_call_sync(connection, PORTAL_BUS_NAME, PORTAL_PATH, SCREEN_CAST_INTERFACE, method, gio.g_variant_new_parsed(parameters), null, 0, -1, null, error);
            if (reply == null) {
                throw new CaptureException("message.voicechat.screen_share.portal_failed", takeError(error));
            }
            gio.g_variant_unref(reply);
            long deadline = System.currentTimeMillis() + REQUEST_TIMEOUT_MILLIS;
            while (!response.received) {
                if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                    throw new CaptureException("message.voicechat.screen_share.portal_cancelled");
                }
                if (System.currentTimeMillis() > deadline) {
                    throw new CaptureException("message.voicechat.screen_share.portal_failed", method);
                }
                if (gio.g_main_context_iteration(mainContext, 0) == 0) {
                    sleep(POLL_INTERVAL_MILLIS);
                }
            }
        } finally {
            gio.g_dbus_connection_signal_unsubscribe(connection, subscription);
            Reference.reachabilityFence(callback);
        }
        if (response.code != 0) {
            response.close(gio);
            if (response.code == 1) {
                throw new CaptureException("message.voicechat.screen_share.portal_cancelled");
            }
            throw new CaptureException("message.voicechat.screen_share.portal_failed", method);
        }
        return response;
    }

    private int readUintProperty(String name) {
        PointerByReference error = new PointerByReference();
        Pointer reply = gio.g_dbus_connection_call_sync(connection, PORTAL_BUS_NAME, PORTAL_PATH, "org.freedesktop.DBus.Properties", "Get", gio.g_variant_new_parsed("('" + SCREEN_CAST_INTERFACE + "', '" + name + "')"), null, 0, -1, null, error);
        if (reply == null) {
            takeError(error);
            return 0;
        }
        try {
            Pointer boxed = gio.g_variant_get_child_value(reply, new NativeLong(0L));
            Pointer value = gio.g_variant_get_variant(boxed);
            int result = gio.g_variant_get_uint32(value);
            gio.g_variant_unref(value);
            gio.g_variant_unref(boxed);
            return result;
        } finally {
            gio.g_variant_unref(reply);
        }
    }

    private int readNodeId(PortalResponse started) throws CaptureException {
        Pointer streams = started.lookup(gio, "streams");
        if (streams == null) {
            throw new CaptureException("message.voicechat.screen_share.portal_failed", "Start");
        }
        try {
            if (gio.g_variant_n_children(streams).longValue() <= 0L) {
                throw new CaptureException("message.voicechat.screen_share.portal_cancelled");
            }
            Pointer first = gio.g_variant_get_child_value(streams, new NativeLong(0L));
            Pointer node = gio.g_variant_get_child_value(first, new NativeLong(0L));
            int nodeId = gio.g_variant_get_uint32(node);
            gio.g_variant_unref(node);
            gio.g_variant_unref(first);
            return nodeId;
        } finally {
            gio.g_variant_unref(streams);
        }
    }

    private int openPipeWireRemote(String session) throws CaptureException {
        PointerByReference error = new PointerByReference();
        PointerByReference fdList = new PointerByReference();
        Pointer reply = gio.g_dbus_connection_call_with_unix_fd_list_sync(connection, PORTAL_BUS_NAME, PORTAL_PATH, SCREEN_CAST_INTERFACE, "OpenPipeWireRemote", gio.g_variant_new_parsed("(objectpath '" + session + "', @a{sv} {})"), null, 0, -1, null, fdList, null, error);
        if (reply == null) {
            throw new CaptureException("message.voicechat.screen_share.portal_failed", takeError(error));
        }
        try {
            if (fdList.getValue() == null) {
                throw new CaptureException("message.voicechat.screen_share.portal_failed", "OpenPipeWireRemote");
            }
            Pointer handle = gio.g_variant_get_child_value(reply, new NativeLong(0L));
            int index = gio.g_variant_get_handle(handle);
            gio.g_variant_unref(handle);
            int fd = gio.g_unix_fd_list_get(fdList.getValue(), index, error);
            if (fd < 0) {
                throw new CaptureException("message.voicechat.screen_share.portal_failed", takeError(error));
            }
            return fd;
        } finally {
            gio.g_variant_unref(reply);
            if (fdList.getValue() != null) {
                gio.g_object_unref(fdList.getValue());
            }
        }
    }

    private void startStream(int fd, int nodeId) throws CaptureException {
        pipeWire.pw_init(null, null);
        threadLoop = pipeWire.pw_thread_loop_new("VoiceChatScreenCapture", null);
        if (threadLoop == null) {
            throw new CaptureException("message.voicechat.screen_share.capture_failed", "pw_thread_loop_new");
        }
        pipeWire.pw_thread_loop_lock(threadLoop);
        try {
            context = pipeWire.pw_context_new(pipeWire.pw_thread_loop_get_loop(threadLoop), null, new NativeLong(0L));
            if (context == null) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "pw_context_new");
            }
            if (pipeWire.pw_thread_loop_start(threadLoop) < 0) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "pw_thread_loop_start");
            }
            core = pipeWire.pw_context_connect_fd(context, fd, null, new NativeLong(0L));
            if (core == null) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "pw_context_connect_fd");
            }
            Pointer properties = pipeWire.pw_properties_new("media.type", "Video", "media.category", "Capture", "media.role", "Screen", null);
            stream = pipeWire.pw_stream_new(core, "VoiceChatScreenShare", properties);
            if (stream == null) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "pw_stream_new");
            }
            events.setInt(0L, PW_VERSION_STREAM_EVENTS);
            events.setPointer(eventOffset(STREAM_EVENT_STATE_CHANGED), CallbackReference.getFunctionPointer(stateChangedCallback));
            events.setPointer(eventOffset(STREAM_EVENT_PARAM_CHANGED), CallbackReference.getFunctionPointer(paramChangedCallback));
            events.setPointer(eventOffset(STREAM_EVENT_PROCESS), CallbackReference.getFunctionPointer(processCallback));
            pipeWire.pw_stream_add_listener(stream, hook, events, null);
            Memory format = buildEnumFormat();
            int result = pipeWire.pw_stream_connect(stream, PW_DIRECTION_INPUT, nodeId, PW_STREAM_FLAG_AUTOCONNECT | PW_STREAM_FLAG_MAP_BUFFERS, new Pointer[]{format}, 1);
            if (result < 0) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", "pw_stream_connect " + result);
            }
        } finally {
            pipeWire.pw_thread_loop_unlock(threadLoop);
        }
    }

    private static long eventOffset(int index) {
        return 8L + (long) index * Native.POINTER_SIZE;
    }

    private void onStateChanged(Pointer data, int oldState, int state, String error) {
        if (state == PW_STREAM_STATE_ERROR) {
            streamError = error == null ? "PipeWire stream error" : error;
        } else if (state == PW_STREAM_STATE_UNCONNECTED && oldState >= PW_STREAM_STATE_STREAMING - 1) {
            streamEnded = true;
        }
        synchronized (frameLock) {
            frameLock.notifyAll();
        }
    }

    private void onParamChanged(Pointer data, int id, Pointer param) {
        if (id != SPA_PARAM_FORMAT || param == null || param.getInt(4L) != SPA_TYPE_OBJECT) {
            return;
        }
        long end = 8L + Integer.toUnsignedLong(param.getInt(0L));
        long offset = 16L;
        while (offset + 16L <= end) {
            int key = param.getInt(offset);
            int valueSize = param.getInt(offset + 8L);
            int valueType = param.getInt(offset + 12L);
            long valueBody = offset + 16L;
            if (valueType == SPA_TYPE_CHOICE) {
                valueType = param.getInt(valueBody + 12L);
                valueBody += 16L;
            }
            if (key == SPA_FORMAT_VIDEO_FORMAT && valueType == SPA_TYPE_ID) {
                videoFormat = param.getInt(valueBody);
            } else if (key == SPA_FORMAT_VIDEO_SIZE && valueType == SPA_TYPE_RECTANGLE) {
                videoWidth = param.getInt(valueBody);
                videoHeight = param.getInt(valueBody + 4L);
            }
            offset += 16L + align(valueSize);
        }
        Memory buffers = buildBuffersParam();
        pipeWire.pw_stream_update_params(stream, new Pointer[]{buffers}, 1);
    }

    private void onProcess() {
        Pointer buffer = pipeWire.pw_stream_dequeue_buffer(stream);
        if (buffer == null) {
            return;
        }
        try {
            copyBuffer(buffer.getPointer(0L));
        } finally {
            pipeWire.pw_stream_queue_buffer(stream, buffer);
        }
    }

    private void copyBuffer(Pointer spaBuffer) {
        int width = videoWidth;
        int height = videoHeight;
        if (spaBuffer == null || spaBuffer.getInt(4L) <= 0 || width <= 0 || height <= 0) {
            return;
        }
        Pointer spaData = spaBuffer.getPointer(16L);
        Pointer pixels = spaData.getPointer(24L);
        Pointer chunk = spaData.getPointer(32L);
        if (pixels == null || chunk == null || (chunk.getInt(12L) & SPA_CHUNK_FLAG_CORRUPTED) != 0) {
            return;
        }
        long chunkOffset = Integer.toUnsignedLong(chunk.getInt(0L));
        long chunkSize = Integer.toUnsignedLong(chunk.getInt(4L));
        int stride = chunk.getInt(8L);
        if (stride <= 0) {
            stride = width * Integer.BYTES;
        }
        if (chunkSize < (long) stride * (height - 1) + (long) width * Integer.BYTES) {
            return;
        }
        int format = videoFormat;
        if (writeFrame == null || writeFrame.length != width * height) {
            writeFrame = new int[width * height];
        }
        for (int y = 0; y < height; y++) {
            pixels.read(chunkOffset + (long) y * stride, writeFrame, y * width, width);
        }
        if (format == VIDEO_FORMAT_RGBX || format == VIDEO_FORMAT_RGBA) {
            PixelFormats.swapRedBlue(writeFrame);
        }
        synchronized (frameLock) {
            int[] filled = writeFrame;
            writeFrame = latestFrame;
            latestFrame = filled;
            freshFrame = true;
            latestWidth = width;
            latestHeight = height;
            latestFrameNumber++;
            frameLock.notifyAll();
        }
    }

    @Override
    public RawFrame grab() throws CaptureException {
        synchronized (frameLock) {
            long deadline = System.currentTimeMillis() + FIRST_FRAME_TIMEOUT_MILLIS;
            while (latestFrameNumber == 0L && streamError == null && !streamEnded) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0L) {
                    throw new CaptureException("message.voicechat.screen_share.capture_failed", "No frames received from PipeWire");
                }
                try {
                    frameLock.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new CaptureException("message.voicechat.screen_share.portal_cancelled");
                }
            }
            if (streamError != null) {
                throw new CaptureException("message.voicechat.screen_share.capture_failed", streamError);
            }
            if (streamEnded) {
                throw new CaptureException("message.voicechat.screen_share.portal_ended");
            }
            if (freshFrame) {
                int[] previous = outputFrame;
                outputFrame = latestFrame;
                latestFrame = previous;
                outputWidth = latestWidth;
                outputHeight = latestHeight;
                freshFrame = false;
            }
            return new RawFrame(outputFrame, outputWidth, outputHeight, outputWidth);
        }
    }

    @Override
    public void close() {
        closeStream();
        closeSession(sessionHandle);
        gio.g_object_unref(connection);
    }

    private void closeStream() {
        if (threadLoop == null) {
            return;
        }
        pipeWire.pw_thread_loop_lock(threadLoop);
        if (stream != null) {
            pipeWire.pw_stream_disconnect(stream);
            pipeWire.pw_stream_destroy(stream);
            stream = null;
        }
        if (core != null) {
            pipeWire.pw_core_disconnect(core);
            core = null;
        }
        pipeWire.pw_thread_loop_unlock(threadLoop);
        pipeWire.pw_thread_loop_stop(threadLoop);
        if (context != null) {
            pipeWire.pw_context_destroy(context);
            context = null;
        }
        pipeWire.pw_thread_loop_destroy(threadLoop);
        threadLoop = null;
    }

    private void closeSession(String session) {
        if (session == null) {
            return;
        }
        PointerByReference error = new PointerByReference();
        Pointer reply = gio.g_dbus_connection_call_sync(connection, PORTAL_BUS_NAME, session, "org.freedesktop.portal.Session", "Close", null, null, 0, -1, null, error);
        if (reply == null) {
            takeError(error);
        } else {
            gio.g_variant_unref(reply);
        }
    }

    private String takeError(PointerByReference error) {
        Pointer value = error.getValue();
        if (value == null) {
            return "unknown";
        }
        String message = value.getPointer(8L).getString(0L);
        gio.g_error_free(value);
        return message;
    }

    private static void sleep(long millis) throws CaptureException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CaptureException("message.voicechat.screen_share.portal_cancelled");
        }
    }

    private static long align(int size) {
        return (Integer.toUnsignedLong(size) + 7L) & ~7L;
    }

    private static Memory buildEnumFormat() {
        PodWriter writer = new PodWriter();
        int objectStart = writer.beginObject(SPA_TYPE_OBJECT_FORMAT, SPA_PARAM_ENUM_FORMAT);
        writer.idProperty(SPA_FORMAT_MEDIA_TYPE, SPA_MEDIA_TYPE_VIDEO);
        writer.idProperty(SPA_FORMAT_MEDIA_SUBTYPE, SPA_MEDIA_SUBTYPE_RAW);
        writer.choiceProperty(SPA_FORMAT_VIDEO_FORMAT, SPA_CHOICE_ENUM, SPA_TYPE_ID, 4, VIDEO_FORMAT_BGRX, VIDEO_FORMAT_BGRX, VIDEO_FORMAT_BGRA, VIDEO_FORMAT_RGBX, VIDEO_FORMAT_RGBA);
        writer.choiceProperty(SPA_FORMAT_VIDEO_SIZE, SPA_CHOICE_RANGE, SPA_TYPE_RECTANGLE, 8, 1920, 1080, 1, 1, 16384, 16384);
        writer.choiceProperty(SPA_FORMAT_VIDEO_FRAMERATE, SPA_CHOICE_RANGE, SPA_TYPE_FRACTION, 8, 30, 1, 0, 1, 360, 1);
        writer.endObject(objectStart);
        return writer.toMemory();
    }

    private static Memory buildBuffersParam() {
        PodWriter writer = new PodWriter();
        int objectStart = writer.beginObject(SPA_TYPE_OBJECT_PARAM_BUFFERS, SPA_PARAM_BUFFERS);
        writer.choiceProperty(SPA_PARAM_BUFFERS_DATA_TYPE, SPA_CHOICE_FLAGS, SPA_TYPE_INT, 4, (1 << SPA_DATA_MEM_PTR) | (1 << SPA_DATA_MEM_FD));
        writer.endObject(objectStart);
        return writer.toMemory();
    }

    private static final class PodWriter {

        private final ByteBuffer buffer = ByteBuffer.allocate(512).order(ByteOrder.nativeOrder());

        int beginObject(int objectType, int objectId) {
            int start = buffer.position();
            buffer.putInt(0);
            buffer.putInt(SPA_TYPE_OBJECT);
            buffer.putInt(objectType);
            buffer.putInt(objectId);
            return start;
        }

        void endObject(int start) {
            buffer.putInt(start, buffer.position() - start - 8);
        }

        void idProperty(int key, int value) {
            buffer.putInt(key);
            buffer.putInt(0);
            buffer.putInt(4);
            buffer.putInt(SPA_TYPE_ID);
            buffer.putInt(value);
            pad();
        }

        void choiceProperty(int key, int choiceType, int childType, int childSize, int... values) {
            buffer.putInt(key);
            buffer.putInt(0);
            buffer.putInt(16 + values.length * Integer.BYTES);
            buffer.putInt(SPA_TYPE_CHOICE);
            buffer.putInt(choiceType);
            buffer.putInt(0);
            buffer.putInt(childSize);
            buffer.putInt(childType);
            for (int value : values) {
                buffer.putInt(value);
            }
            pad();
        }

        private void pad() {
            while (buffer.position() % 8 != 0) {
                buffer.put((byte) 0);
            }
        }

        Memory toMemory() {
            Memory memory = new Memory(buffer.position());
            memory.write(0L, buffer.array(), 0, buffer.position());
            return memory;
        }
    }

    private static final class PortalResponse {
        private volatile boolean received;
        private volatile int code;
        private volatile Pointer results;

        Pointer lookup(Gio gio, String key) {
            return results == null ? null : gio.g_variant_lookup_value(results, key, null);
        }

        void close(Gio gio) {
            if (results != null) {
                gio.g_variant_unref(results);
                results = null;
            }
        }
    }

    interface SignalCallback extends Callback {
        void invoke(Pointer connection, String sender, String path, String iface, String signal, Pointer parameters, Pointer userData);
    }

    interface StateChangedCallback extends Callback {
        void invoke(Pointer data, int oldState, int state, String error);
    }

    interface ParamChangedCallback extends Callback {
        void invoke(Pointer data, int id, Pointer param);
    }

    interface ProcessCallback extends Callback {
        void invoke(Pointer data);
    }

    interface Gio extends Library {

        Pointer g_bus_get_sync(int busType, Pointer cancellable, PointerByReference error);

        String g_dbus_connection_get_unique_name(Pointer connection);

        Pointer g_dbus_connection_call_sync(Pointer connection, String busName, String objectPath, String interfaceName, String methodName, Pointer parameters, Pointer replyType, int flags, int timeout, Pointer cancellable, PointerByReference error);

        Pointer g_dbus_connection_call_with_unix_fd_list_sync(Pointer connection, String busName, String objectPath, String interfaceName, String methodName, Pointer parameters, Pointer replyType, int flags, int timeout, Pointer fdList, PointerByReference outFdList, Pointer cancellable, PointerByReference error);

        int g_dbus_connection_signal_subscribe(Pointer connection, String sender, String interfaceName, String member, String objectPath, String arg0, int flags, SignalCallback callback, Pointer userData, Pointer userDataFreeFunc);

        void g_dbus_connection_signal_unsubscribe(Pointer connection, int subscriptionId);

        Pointer g_variant_new_parsed(String format, Object... arguments);

        Pointer g_variant_get_child_value(Pointer value, NativeLong index);

        NativeLong g_variant_n_children(Pointer value);

        Pointer g_variant_lookup_value(Pointer dictionary, String key, Pointer expectedType);

        Pointer g_variant_get_variant(Pointer value);

        int g_variant_get_uint32(Pointer value);

        int g_variant_get_handle(Pointer value);

        String g_variant_get_string(Pointer value, Pointer length);

        void g_variant_unref(Pointer value);

        int g_unix_fd_list_get(Pointer list, int index, PointerByReference error);

        Pointer g_main_context_new();

        void g_main_context_push_thread_default(Pointer context);

        void g_main_context_pop_thread_default(Pointer context);

        int g_main_context_iteration(Pointer context, int mayBlock);

        void g_main_context_unref(Pointer context);

        void g_object_unref(Pointer object);

        void g_error_free(Pointer error);
    }

    interface PipeWire extends Library {

        void pw_init(Pointer argc, Pointer argv);

        Pointer pw_thread_loop_new(String name, Pointer properties);

        Pointer pw_thread_loop_get_loop(Pointer loop);

        int pw_thread_loop_start(Pointer loop);

        void pw_thread_loop_stop(Pointer loop);

        void pw_thread_loop_lock(Pointer loop);

        void pw_thread_loop_unlock(Pointer loop);

        void pw_thread_loop_destroy(Pointer loop);

        Pointer pw_context_new(Pointer loop, Pointer properties, NativeLong userDataSize);

        void pw_context_destroy(Pointer context);

        Pointer pw_context_connect_fd(Pointer context, int fd, Pointer properties, NativeLong userDataSize);

        int pw_core_disconnect(Pointer core);

        Pointer pw_properties_new(String key, Object... rest);

        Pointer pw_stream_new(Pointer core, String name, Pointer properties);

        void pw_stream_add_listener(Pointer stream, Pointer listener, Pointer events, Pointer data);

        int pw_stream_connect(Pointer stream, int direction, int targetId, int flags, Pointer[] params, int paramCount);

        int pw_stream_update_params(Pointer stream, Pointer[] params, int paramCount);

        Pointer pw_stream_dequeue_buffer(Pointer stream);

        int pw_stream_queue_buffer(Pointer stream, Pointer buffer);

        int pw_stream_disconnect(Pointer stream);

        void pw_stream_destroy(Pointer stream);
    }

}
