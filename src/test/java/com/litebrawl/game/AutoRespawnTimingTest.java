package com.litebrawl.game;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AutoRespawnTimingTest {

    @Test
    @DisplayName("立即重生后，零秒自动再进场也要等回大厅整理完成")
    void immediateRespawnWaitsForLobbyCleanup() {
        assertEquals(3L, AutoRespawnService.respawnDelayTicks(0, true));
        assertEquals(20L, AutoRespawnService.respawnDelayTicks(1, true));
        assertEquals(1L, AutoRespawnService.respawnDelayTicks(0, false));
    }
}
