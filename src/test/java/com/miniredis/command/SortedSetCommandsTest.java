package com.miniredis.command;

import com.miniredis.config.ServerConfig;
import com.miniredis.persistence.AofManager;
import com.miniredis.protocol.RespType;
import com.miniredis.protocol.RespValue;
import com.miniredis.storage.ConcurrentStorageEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SortedSetCommandsTest {

    private ConcurrentStorageEngine engine;
    private CommandDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        engine = new ConcurrentStorageEngine();
        dispatcher = new CommandDispatcher(engine);
    }

    private RespValue cmd(String... parts) {
        List<RespValue> list = new ArrayList<>(parts.length);
        for (String p : parts) {
            list.add(RespValue.bulkString(p));
        }
        return RespValue.array(list);
    }

    private List<String> asStrings(RespValue val) {
        assertEquals(RespType.ARRAY, val.getType());
        List<RespValue> els = ((RespValue.RespArray) val).elements();
        List<String> out = new ArrayList<>(els.size());
        for (RespValue el : els) {
            out.add(((RespValue.RespBulkString) el).asUtf8String());
        }
        return out;
    }

    @Test
    void testZaddOrderingTieBreakingAndOptions() {
        assertEquals(3L, ((RespValue.RespInteger) dispatcher.dispatch(
                cmd("ZADD", "leaderboard", "100", "alice", "200", "bob", "100", "aaron")
        )).value());

        assertEquals(List.of("aaron", "alice", "bob"),
                asStrings(dispatcher.dispatch(cmd("ZRANGE", "leaderboard", "0", "-1"))));

        assertEquals(List.of("bob", "200", "alice", "100", "aaron", "100"),
                asStrings(dispatcher.dispatch(cmd("ZREVRANGE", "leaderboard", "0", "-1", "WITHSCORES"))));

        // NX prevents updating existing score
        assertEquals(0L, ((RespValue.RespInteger) dispatcher.dispatch(
                cmd("ZADD", "leaderboard", "NX", "999", "alice")
        )).value());
        assertEquals("100", ((RespValue.RespBulkString) dispatcher.dispatch(cmd("ZSCORE", "leaderboard", "alice"))).asUtf8String());

        // XX updates existing without inserting new members; CH counts changes
        assertEquals(1L, ((RespValue.RespInteger) dispatcher.dispatch(
                cmd("ZADD", "leaderboard", "XX", "CH", "250", "alice", "300", "charlie")
        )).value());
        assertEquals(3L, ((RespValue.RespInteger) dispatcher.dispatch(cmd("ZCARD", "leaderboard"))).value());
        assertTrue(((RespValue.RespBulkString) dispatcher.dispatch(cmd("ZSCORE", "leaderboard", "charlie"))).isNull());
    }

    @Test
    void testZcountZincrbyZremAndEmptyCleanup() {
        dispatcher.dispatch(cmd("ZADD", "scores", "1.5", "m1", "2.5", "m2", "5.0", "m3"));

        assertEquals(2L, ((RespValue.RespInteger) dispatcher.dispatch(cmd("ZCOUNT", "scores", "1.5", "3.0"))).value());
        assertEquals(3L, ((RespValue.RespInteger) dispatcher.dispatch(cmd("ZCOUNT", "scores", "-inf", "+inf"))).value());

        RespValue incr = dispatcher.dispatch(cmd("ZINCRBY", "scores", "3.5", "m1"));
        assertEquals("5", ((RespValue.RespBulkString) incr).asUtf8String());

        assertEquals("zset", ((RespValue.RespSimpleString) dispatcher.dispatch(cmd("TYPE", "scores"))).value());

        assertEquals(3L, ((RespValue.RespInteger) dispatcher.dispatch(cmd("ZREM", "scores", "m1", "m2", "m3", "missing"))).value());
        assertEquals(0L, ((RespValue.RespInteger) dispatcher.dispatch(cmd("EXISTS", "scores"))).value());
    }

    @Test
    void testWrongTypeAndAofReplayRewrite(@TempDir Path tempDir) throws Exception {
        dispatcher.dispatch(cmd("SET", "strkey", "hello"));
        RespValue wrong = dispatcher.dispatch(cmd("ZADD", "strkey", "1", "a"));
        assertEquals(RespType.ERROR, wrong.getType());

        ServerConfig config = ServerConfig.builder()
                .persistenceEnabled(true)
                .dataDir(tempDir)
                .build();

        AofManager aof = new AofManager(config);
        aof.start();
        CommandDispatcher persistentDispatcher = new CommandDispatcher(engine, aof);

        persistentDispatcher.dispatch(cmd("ZADD", "z1", "10", "x", "20", "y"));
        persistentDispatcher.dispatch(cmd("ZINCRBY", "z1", "5", "x"));
        persistentDispatcher.dispatch(cmd("ZREM", "z1", "y"));
        aof.rewrite(engine);
        aof.close();

        ConcurrentStorageEngine recovered = new ConcurrentStorageEngine();
        AofManager replayAof = new AofManager(config);
        replayAof.replay(recovered);

        CommandDispatcher recoveredDispatcher = new CommandDispatcher(recovered);
        assertEquals(List.of("x", "15"),
                asStrings(recoveredDispatcher.dispatch(cmd("ZRANGE", "z1", "0", "-1", "WITHSCORES"))));
    }
}
