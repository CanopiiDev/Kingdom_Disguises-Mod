package dev.canopii.kingdomnpcs.sequence;

import java.util.List;

/** A parsed sequence statement. */
public sealed interface Node {

    int line();

    /** A single command with its arguments, e.g. {@code wait 2s}. */
    record Command(int line, String name, List<String> args) implements Node {
    }

    /** {@code repeat <n|forever> { ... }}; count -1 means forever. */
    record Repeat(int line, int count, List<Node> body) implements Node {
    }

    /** {@code if <condition...> { ... } else { ... }}. */
    record If(int line, List<String> condition, List<Node> then, List<Node> otherwise) implements Node {
    }

    /** {@code npc <name> { ... }}: runs the block on another NPC at the same time. */
    record OnNpc(int line, String npc, List<Node> body) implements Node {
    }
}
