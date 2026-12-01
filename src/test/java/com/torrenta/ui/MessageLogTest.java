package com.torrenta.ui;

import java.time.Instant;
import java.util.List;

import com.torrenta.engine.EngineEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The status bar's history: pure, no toolkit. */
class MessageLogTest {

    private static void add(MessageLog log, String text, long second) {
        log.add(text, EngineEvent.Level.INFO, Instant.ofEpochSecond(second));
    }

    @Test
    void readsNewestFirst() {
        MessageLog log = new MessageLog();
        add(log, "first", 1);
        add(log, "second", 2);
        add(log, "third", 3);
        List<MessageLog.Entry> entries = log.entries();
        assertEquals(3, entries.size());
        assertEquals("third", entries.get(0).text());
        assertEquals("second", entries.get(1).text());
        assertEquals("first", entries.get(2).text());
        assertEquals(Instant.ofEpochSecond(3), entries.get(0).at());
    }

    @Test
    void aBlankLineClearsTheStatusBarAndIsNotAMessage() {
        MessageLog log = new MessageLog();
        add(log, null, 1);
        add(log, "", 2);
        add(log, "   ", 3);
        assertTrue(log.isEmpty());
        assertEquals(0, log.entries().size());
    }

    @Test
    void theOldestGoWhenFull() {
        MessageLog log = new MessageLog();
        int total = MessageLog.MAX_ENTRIES + 50;
        for (int i = 0; i < total; i++) add(log, "m" + i, i);
        assertEquals(MessageLog.MAX_ENTRIES, log.size());
        List<MessageLog.Entry> entries = log.entries();
        assertEquals("m" + (total - 1), entries.get(0).text());
        assertEquals("m50", entries.get(entries.size() - 1).text());
    }

    @Test
    void aLevelIsKeptAndAMissingOneIsInfo() {
        MessageLog log = new MessageLog();
        log.add("bad", EngineEvent.Level.ERROR, Instant.EPOCH);
        log.add("odd", null, Instant.EPOCH);
        assertEquals(EngineEvent.Level.INFO, log.entries().get(0).level());
        assertEquals(EngineEvent.Level.ERROR, log.entries().get(1).level());
    }

    @Test
    void theSameLineAgainSoonIsCountedAndMovedToTheTop() {
        MessageLog log = new MessageLog();
        log.add("IP filter cleared", EngineEvent.Level.INFO, Instant.ofEpochSecond(1));
        log.add("Port mapped", EngineEvent.Level.INFO, Instant.ofEpochSecond(2));
        log.add("IP filter cleared", EngineEvent.Level.INFO, Instant.ofEpochSecond(3));
        List<MessageLog.Entry> entries = log.entries();
        assertEquals(2, entries.size());
        assertEquals("IP filter cleared ×2", entries.get(0).text());
        assertEquals(2, entries.get(0).count());
        assertEquals(Instant.ofEpochSecond(3), entries.get(0).at());
        assertEquals("Port mapped", entries.get(1).text());
    }

    @Test
    void theSameWordsAtAnotherLevelOrLaterAreANewLine() {
        MessageLog log = new MessageLog();
        log.add("tracker down", EngineEvent.Level.INFO, Instant.ofEpochSecond(1));
        log.add("tracker down", EngineEvent.Level.WARNING, Instant.ofEpochSecond(1));
        log.add("tracker down", EngineEvent.Level.WARNING, Instant.ofEpochSecond(100));
        assertEquals(3, log.size());
    }

    @Test
    void clearEmptiesTheLog() {
        MessageLog log = new MessageLog();
        add(log, "a", 1);
        add(log, "b", 2);
        log.clear();
        assertTrue(log.isEmpty());
        assertEquals(0, log.size());
    }

    @Test
    void errorsCountUntilTheHistoryIsOpenedOrCleared() {
        MessageLog log = new MessageLog();
        int[] told = {0};
        log.setOnChange(() -> told[0]++);
        log.add("fine", EngineEvent.Level.INFO, Instant.EPOCH);
        log.add("careful", EngineEvent.Level.WARNING, Instant.EPOCH);
        log.add("broke", EngineEvent.Level.ERROR, Instant.EPOCH);
        log.add("broke again", EngineEvent.Level.ERROR, Instant.EPOCH);
        assertEquals(2, log.unreadErrors(), "warnings are not errors");
        assertEquals(4, told[0]);
        log.markRead();
        assertEquals(0, log.unreadErrors());
        log.add("broke a third time", EngineEvent.Level.ERROR, Instant.EPOCH);
        assertEquals(1, log.unreadErrors());
        log.clear();
        assertEquals(0, log.unreadErrors());
        assertTrue(log.isEmpty());
    }

    @Test
    void anEvictedErrorStillCounts() {
        MessageLog log = new MessageLog();
        log.add("the error", EngineEvent.Level.ERROR, Instant.EPOCH);
        for (int i = 0; i < MessageLog.MAX_ENTRIES; i++)
            log.add("line " + i, EngineEvent.Level.INFO, Instant.EPOCH.plusSeconds(i + 100));
        assertTrue(log.entries().stream().noneMatch(e -> e.words().equals("the error")), "dropped off the end");
        assertEquals(1, log.unreadErrors());
    }
}
