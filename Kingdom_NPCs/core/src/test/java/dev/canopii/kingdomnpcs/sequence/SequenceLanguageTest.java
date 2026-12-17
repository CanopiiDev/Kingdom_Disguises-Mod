package dev.canopii.kingdomnpcs.sequence;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SequenceLanguageTest {

    @Test
    void parsesStatementsBlocksAndComments() {
        List<Node> nodes = SequenceParser.parse("""
                # greeting
                look @player; say "Hello, \\"friend\\""
                repeat 3 { animate nod; wait 10 }
                if flag open and not night {
                  move 1 2 3 run
                } else if chance 50 {
                  say a
                } else {
                  say b
                }
                npc bob { play intro }
                repeat forever { wait 1s }
                """);
        assertEquals(6, nodes.size());
        Node.Command say = (Node.Command) nodes.get(1);
        assertEquals("say", say.name());
        assertEquals(List.of("Hello, \"friend\""), say.args());
        Node.Repeat repeat = (Node.Repeat) nodes.get(2);
        assertEquals(3, repeat.count());
        assertEquals(2, repeat.body().size());
        Node.If branch = (Node.If) nodes.get(3);
        assertEquals(List.of("flag", "open", "and", "not", "night"), branch.condition());
        assertInstanceOf(Node.If.class, branch.otherwise().get(0), "else if nests");
        assertEquals("bob", ((Node.OnNpc) nodes.get(4)).npc());
        assertEquals(-1, ((Node.Repeat) nodes.get(5)).count());
        assertEquals(2, say.line(), "line numbers count from 1");
    }

    @Test
    void reportsErrorsWithLineNumbers() {
        SequenceException e = assertThrows(SequenceException.class, () -> SequenceParser.parse("wait 1\nwiat 2"));
        assertTrue(e.getMessage().contains("2"), e.getMessage());
        assertThrows(SequenceException.class, () -> SequenceParser.parse("repeat 2 { wait 1"));
        assertThrows(SequenceException.class, () -> SequenceParser.parse("}"));
        assertThrows(SequenceException.class, () -> SequenceParser.parse("say \"unclosed"));
        assertThrows(SequenceException.class, () -> SequenceParser.parse("if bogus { wait 1 }"));
    }

    private record Env(Set<String> flags, boolean day, boolean player) implements Conditions.Env {
        public boolean flag(String name) { return flags.contains(name); }
        public boolean playerWithin(double range) { return range >= 5; }
        public boolean isDay() { return day; }
        public boolean busy(String npc) { return npc.equals("bob"); }
        public boolean hasPlayer() { return player; }
    }

    private static boolean eval(String condition, Env env) {
        return Conditions.evaluate(1, List.of(condition.split(" ")), env);
    }

    @Test
    void evaluatesConditions() {
        Env env = new Env(Set.of("open"), true, false);
        assertTrue(eval("flag open", env));
        assertFalse(eval("flag closed", env));
        assertTrue(eval("not flag closed", env));
        assertTrue(eval("day and flag open", env));
        assertTrue(eval("night or flag open", env));
        assertFalse(eval("night and flag open", env));
        assertTrue(eval("near 10", env));
        assertFalse(eval("near 2", env));
        assertTrue(eval("busy bob", env));
        assertTrue(eval("idle alice", env));
        assertFalse(eval("player", env));
        assertTrue(eval("chance 100", env));
        assertFalse(eval("chance 0", env));
        assertThrows(SequenceException.class, () -> eval("flag", env));
        assertThrows(SequenceException.class, () -> eval("and day", env));
    }

    @Test
    void parsesDurations() {
        assertEquals(40, Durations.parseTicks("40"));
        assertEquals(40, Durations.parseTicks("40t"));
        assertEquals(40, Durations.parseTicks("2s"));
        assertEquals(30, Durations.parseTicks("1.5s"));
        assertEquals(3600, Durations.parseTicks("3m"));
        assertEquals(10, Durations.parseTicks("500ms"));
        assertThrows(IllegalArgumentException.class, () -> Durations.parseTicks("-1"));
        assertThrows(IllegalArgumentException.class, () -> Durations.parseTicks("soon"));
        assertEquals("19t", Durations.format(19));
        assertEquals("2s", Durations.format(40));
        assertEquals("1.50s", Durations.format(30));
        assertEquals("1m05s", Durations.format(1300));
    }
}
