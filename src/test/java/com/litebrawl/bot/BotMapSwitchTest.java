package com.litebrawl.bot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BotMapSwitchTest {

    @Test
    void mapSwitchPreservesBotsAndRecoversAutoCountWhenSnapshotWasZero() {
        assertEquals(4, BotService.wantedBotsAfterSwitch(4, false, 6, 3, 8));
        assertEquals(6, BotService.wantedBotsAfterSwitch(0, true, 6, 3, 2));
        assertEquals(0, BotService.wantedBotsAfterSwitch(0, true, 6, 3, 3));
        assertEquals(0, BotService.wantedBotsAfterSwitch(0, false, 6, 3, 2));
        assertEquals(1, BotService.roomBotCount(0));
        assertEquals(4, BotService.roomBotCount(4));
        assertEquals(16, BotService.roomBotCount(99));
    }
}
