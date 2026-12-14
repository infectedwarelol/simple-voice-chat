package de.maxhenkel.voicechat.voice.server;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenShareRegistryTest {

    private static final int MAX_STREAMS = 2;

    private final UUID groupA = UUID.randomUUID();
    private final UUID groupB = UUID.randomUUID();
    private final UUID sharer = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final UUID outsider = UUID.randomUUID();

    private ScreenShareRegistry registry;
    private Map<UUID, UUID> groups;

    @BeforeEach
    void setUp() {
        registry = new ScreenShareRegistry();
        groups = new HashMap<>();
        groups.put(sharer, groupA);
        groups.put(member, groupA);
        groups.put(outsider, groupB);
        registry.setCapable(sharer, true);
        registry.setCapable(member, true);
        registry.setCapable(outsider, true);
        assertTrue(registry.start(sharer, groupA, 1280, 720, 10, MAX_STREAMS).isSuccess());
    }

    private List<UUID> recipients() {
        List<UUID> result = new ArrayList<>();
        registry.forEachRecipient(sharer, groups::get, result::add);
        return result;
    }

    @Test
    void memberReceivesFrames() {
        assertTrue(registry.subscribe(member, groupA, sharer));
        assertEquals(List.of(member), recipients());
    }

    @Test
    void nonMemberCannotSubscribe() {
        assertFalse(registry.subscribe(outsider, groupB, sharer));
        assertTrue(recipients().isEmpty());
    }

    @Test
    void nonMemberClaimingGroupStillRejectedOnForward() {
        assertTrue(registry.subscribe(outsider, groupA, sharer));
        assertTrue(recipients().isEmpty());
    }

    @Test
    void viewerLeavingGroupStopsReceivingImmediately() {
        registry.subscribe(member, groupA, sharer);
        groups.put(member, groupB);
        assertTrue(recipients().isEmpty());
    }

    @Test
    void sharerLeavingGroupStopsRelay() {
        registry.subscribe(member, groupA, sharer);
        groups.remove(sharer);
        assertTrue(recipients().isEmpty());
    }

    @Test
    void disconnectEndsStreamAndSubscriptions() {
        registry.subscribe(member, groupA, sharer);
        assertTrue(registry.removePlayer(sharer).isPresent());
        assertTrue(recipients().isEmpty());
        assertFalse(registry.isSubscribed(member, sharer));
    }

    @Test
    void endingStreamRevokesViewers() {
        registry.subscribe(member, groupA, sharer);
        registry.end(sharer);
        assertFalse(registry.isSubscribed(member, sharer));
        assertTrue(registry.getViewers().isEmpty());
    }

    @Test
    void pausedStreamRelaysNothing() {
        registry.subscribe(member, groupA, sharer);
        registry.setPaused(sharer, true);
        assertTrue(recipients().isEmpty());
        registry.setPaused(sharer, false);
        assertEquals(List.of(member), recipients());
    }

    @Test
    void incapableViewerRejected() {
        registry.setCapable(member, false);
        assertFalse(registry.subscribe(member, groupA, sharer));
    }

    @Test
    void sharerCannotSubscribeToSelf() {
        assertFalse(registry.subscribe(sharer, groupA, sharer));
    }

    @Test
    void groupStreamLimitEnforced() {
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        registry.setCapable(second, true);
        registry.setCapable(third, true);
        assertTrue(registry.start(second, groupA, 640, 480, 5, MAX_STREAMS).isSuccess());
        ScreenShareRegistry.StartResult result = registry.start(third, groupA, 640, 480, 5, MAX_STREAMS);
        assertFalse(result.isSuccess());
        assertEquals(ScreenShareRegistry.StartFailure.GROUP_LIMIT, result.failure());
    }

    @Test
    void startWithoutGroupRejected() {
        UUID loner = UUID.randomUUID();
        registry.setCapable(loner, true);
        assertEquals(ScreenShareRegistry.StartFailure.NOT_IN_GROUP, registry.start(loner, null, 640, 480, 5, MAX_STREAMS).failure());
    }

    @Test
    void restartInOtherGroupDropsOldViewers() {
        registry.subscribe(member, groupA, sharer);
        assertTrue(registry.start(sharer, groupB, 640, 480, 5, MAX_STREAMS).isSuccess());
        assertFalse(registry.isSubscribed(member, sharer));
    }

}
