package de.maxhenkel.voicechat.voice.server;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

public class ScreenShareRegistry {

    private final Map<UUID, Stream> streams = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> viewersByOwner = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> ownerByViewer = new ConcurrentHashMap<>();
    private final Set<UUID> capablePlayers = ConcurrentHashMap.newKeySet();

    public void setCapable(UUID player, boolean capable) {
        if (capable) {
            capablePlayers.add(player);
        } else {
            capablePlayers.remove(player);
        }
    }

    public boolean isCapable(UUID player) {
        return capablePlayers.contains(player);
    }

    public synchronized StartResult start(UUID owner, @Nullable UUID group, int width, int height, int fps, int maxStreamsPerGroup) {
        if (!capablePlayers.contains(owner)) {
            return StartResult.failure(StartFailure.NOT_CAPABLE);
        }
        if (group == null) {
            return StartResult.failure(StartFailure.NOT_IN_GROUP);
        }
        Stream existing = streams.get(owner);
        if (existing != null && !existing.group().equals(group)) {
            end(owner);
            existing = null;
        }
        if (existing == null && countStreams(group) >= maxStreamsPerGroup) {
            return StartResult.failure(StartFailure.GROUP_LIMIT);
        }
        Stream stream = new Stream(owner, group, width, height, fps, false);
        streams.put(owner, stream);
        return StartResult.success(stream);
    }

    private long countStreams(UUID group) {
        long count = 0L;
        for (Stream stream : streams.values()) {
            if (stream.group().equals(group)) {
                count++;
            }
        }
        return count;
    }

    public synchronized Optional<Stream> update(UUID owner, int width, int height, int fps) {
        Stream stream = streams.get(owner);
        if (stream == null) {
            return Optional.empty();
        }
        Stream updated = new Stream(owner, stream.group(), width, height, fps, stream.paused());
        streams.put(owner, updated);
        return Optional.of(updated);
    }

    public synchronized Optional<Stream> setPaused(UUID owner, boolean paused) {
        Stream stream = streams.get(owner);
        if (stream == null) {
            return Optional.empty();
        }
        Stream updated = new Stream(owner, stream.group(), stream.width(), stream.height(), stream.fps(), paused);
        streams.put(owner, updated);
        return Optional.of(updated);
    }

    public synchronized Optional<Stream> end(UUID owner) {
        Stream stream = streams.remove(owner);
        Set<UUID> viewers = viewersByOwner.remove(owner);
        if (viewers != null) {
            for (UUID viewer : viewers) {
                ownerByViewer.remove(viewer, owner);
            }
        }
        return Optional.ofNullable(stream);
    }

    public synchronized boolean subscribe(UUID viewer, @Nullable UUID viewerGroup, @Nullable UUID owner) {
        unsubscribe(viewer);
        if (owner == null || viewer.equals(owner) || viewerGroup == null || !capablePlayers.contains(viewer)) {
            return false;
        }
        Stream stream = streams.get(owner);
        if (stream == null || !stream.group().equals(viewerGroup)) {
            return false;
        }
        viewersByOwner.computeIfAbsent(owner, key -> ConcurrentHashMap.newKeySet()).add(viewer);
        ownerByViewer.put(viewer, owner);
        return true;
    }

    public synchronized void unsubscribe(UUID viewer) {
        UUID owner = ownerByViewer.remove(viewer);
        if (owner == null) {
            return;
        }
        Set<UUID> viewers = viewersByOwner.get(owner);
        if (viewers != null) {
            viewers.remove(viewer);
        }
    }

    public boolean isSubscribed(UUID viewer, UUID owner) {
        return owner.equals(ownerByViewer.get(viewer));
    }

    public synchronized Optional<Stream> removePlayer(UUID player) {
        unsubscribe(player);
        capablePlayers.remove(player);
        return end(player);
    }

    public int forEachRecipient(UUID owner, Function<UUID, UUID> groupLookup, Consumer<UUID> recipientConsumer) {
        Stream stream = streams.get(owner);
        if (stream == null || stream.paused()) {
            return 0;
        }
        if (!stream.group().equals(groupLookup.apply(owner))) {
            return 0;
        }
        Set<UUID> viewers = viewersByOwner.get(owner);
        if (viewers == null) {
            return 0;
        }
        int count = 0;
        for (UUID viewer : viewers) {
            if (stream.group().equals(groupLookup.apply(viewer)) && capablePlayers.contains(viewer)) {
                recipientConsumer.accept(viewer);
                count++;
            }
        }
        return count;
    }

    public List<UUID> getViewers() {
        return new ArrayList<>(ownerByViewer.keySet());
    }

    @Nullable
    public Stream getStream(UUID owner) {
        return streams.get(owner);
    }

    public List<Stream> getStreamsInGroup(UUID group) {
        List<Stream> result = new ArrayList<>();
        for (Stream stream : streams.values()) {
            if (stream.group().equals(group)) {
                result.add(stream);
            }
        }
        return result;
    }

    public Collection<Stream> getStreams() {
        return Collections.unmodifiableCollection(streams.values());
    }

    public synchronized void clear() {
        streams.clear();
        viewersByOwner.clear();
        ownerByViewer.clear();
        capablePlayers.clear();
    }

    public record Stream(UUID owner, UUID group, int width, int height, int fps, boolean paused) {
    }

    public enum StartFailure {
        NOT_CAPABLE, NOT_IN_GROUP, GROUP_LIMIT
    }

    public record StartResult(@Nullable Stream stream, @Nullable StartFailure failure) {

        public static StartResult success(Stream stream) {
            return new StartResult(stream, null);
        }

        public static StartResult failure(StartFailure failure) {
            return new StartResult(null, failure);
        }

        public boolean isSuccess() {
            return stream != null;
        }
    }

}
