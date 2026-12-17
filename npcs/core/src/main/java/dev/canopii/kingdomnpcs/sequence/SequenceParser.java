package dev.canopii.kingdomnpcs.sequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parses the sequence language. Statements are separated by newlines or {@code ;}; blocks use
 * braces; {@code #} starts a comment; arguments may be quoted with double quotes.
 *
 * <pre>
 * play intro speed 1.5
 * wait 2s
 * repeat 3 { animate nod; wait 10 }
 * if flag door_open { move 10 64 5 run } else { say "The door is closed" }
 * npc guard { play guard_walk }
 * await guard
 * </pre>
 */
public final class SequenceParser {

    /** Every command the runner understands, used to report typos at parse time. */
    public static final Set<String> COMMANDS = Set.of("play", "wait", "animate", "anim", "move", "look", "face",
            "teleport", "tp", "equip", "pose", "swing", "say", "command", "set", "unset", "await", "scene", "stop",
            "reset", "sequence", "run");

    private record Token(String text, boolean quoted, int line) {
        boolean is(String s) {
            return !quoted && text.equals(s);
        }
    }

    private final List<Token> tokens = new ArrayList<>();
    private int pos;

    private SequenceParser(String source) {
        tokenize(source);
    }

    public static List<Node> parse(String source) {
        SequenceParser parser = new SequenceParser(source);
        List<Node> nodes = parser.block(false);
        if (parser.pos < parser.tokens.size()) {
            Token t = parser.tokens.get(parser.pos);
            throw new SequenceException(t.line(), "unexpected '" + t.text() + "'");
        }
        return nodes;
    }

    // ------------------------------------------------------------------ tokens

    private void tokenize(String source) {
        int line = 1;
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '\n') {
                tokens.add(new Token(";", false, line));
                line++;
                i++;
            } else if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '#') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '{' || c == '}' || c == ';') {
                tokens.add(new Token(String.valueOf(c), false, line));
                i++;
            } else if (c == '"') {
                StringBuilder text = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < n) {
                    char d = source.charAt(i);
                    if (d == '\\' && i + 1 < n) {
                        text.append(source.charAt(i + 1));
                        i += 2;
                    } else if (d == '"') {
                        closed = true;
                        i++;
                        break;
                    } else {
                        if (d == '\n') {
                            line++;
                        }
                        text.append(d);
                        i++;
                    }
                }
                if (!closed) {
                    throw new SequenceException(line, "missing closing quote");
                }
                tokens.add(new Token(text.toString(), true, line));
            } else {
                int start = i;
                while (i < n) {
                    char d = source.charAt(i);
                    if (Character.isWhitespace(d) || d == '{' || d == '}' || d == ';' || d == '"' || d == '#') {
                        break;
                    }
                    i++;
                }
                tokens.add(new Token(source.substring(start, i), false, line));
            }
        }
    }

    private Token peek() {
        return pos < tokens.size() ? tokens.get(pos) : null;
    }

    private void skipSeparators() {
        while (peek() != null && peek().is(";")) {
            pos++;
        }
    }

    // ------------------------------------------------------------------ grammar

    private List<Node> block(boolean braced) {
        List<Node> nodes = new ArrayList<>();
        while (true) {
            skipSeparators();
            Token t = peek();
            if (t == null) {
                if (braced) {
                    throw new SequenceException(tokens.isEmpty() ? 1 : tokens.get(tokens.size() - 1).line(),
                            "missing '}'");
                }
                return nodes;
            }
            if (t.is("}")) {
                if (!braced) {
                    throw new SequenceException(t.line(), "unexpected '}'");
                }
                pos++;
                return nodes;
            }
            nodes.add(statement());
        }
    }

    private List<Node> braced(int line, String what) {
        skipNewlinesBeforeBrace();
        Token t = peek();
        if (t == null || !t.is("{")) {
            throw new SequenceException(line, what + " needs a { ... } block");
        }
        pos++;
        return block(true);
    }

    private void skipNewlinesBeforeBrace() {
        int save = pos;
        skipSeparators();
        if (peek() == null || !peek().is("{")) {
            pos = save;
        }
    }

    private List<String> wordsUntilBrace() {
        List<String> words = new ArrayList<>();
        while (peek() != null && !peek().is("{") && !peek().is(";") && !peek().is("}")) {
            words.add(tokens.get(pos++).text());
        }
        return words;
    }

    private Node statement() {
        Token head = tokens.get(pos++);
        int line = head.line();
        String name = head.text().toLowerCase(Locale.ROOT);
        switch (name) {
            case "repeat" -> {
                List<String> args = wordsUntilBrace();
                if (args.size() != 1) {
                    throw new SequenceException(line, "use: repeat <count|forever> { ... }");
                }
                int count;
                if (args.get(0).equalsIgnoreCase("forever")) {
                    count = -1;
                } else {
                    try {
                        count = Integer.parseInt(args.get(0));
                    } catch (NumberFormatException e) {
                        throw new SequenceException(line, "repeat count must be a number or 'forever'");
                    }
                    if (count < 0 || count > 100000) {
                        throw new SequenceException(line, "repeat count must be 0..100000");
                    }
                }
                return new Node.Repeat(line, count, braced(line, "repeat"));
            }
            case "if" -> {
                List<String> condition = wordsUntilBrace();
                if (condition.isEmpty()) {
                    throw new SequenceException(line, "if needs a condition");
                }
                Conditions.validate(line, condition);
                List<Node> then = braced(line, "if");
                List<Node> otherwise = List.of();
                int save = pos;
                skipSeparators();
                if (peek() != null && peek().is("else")) {
                    pos++;
                    if (peek() != null && peek().is("if")) {
                        otherwise = List.of(statement());
                    } else {
                        otherwise = braced(line, "else");
                    }
                } else {
                    pos = save;
                }
                return new Node.If(line, condition, then, otherwise);
            }
            case "npc" -> {
                List<String> args = wordsUntilBrace();
                if (args.size() != 1) {
                    throw new SequenceException(line, "use: npc <name> { ... }");
                }
                return new Node.OnNpc(line, args.get(0).toLowerCase(Locale.ROOT), braced(line, "npc"));
            }
            default -> {
                if (head.quoted() || !COMMANDS.contains(name)) {
                    throw new SequenceException(line, "unknown command '" + head.text() + "'");
                }
                List<String> args = new ArrayList<>();
                while (peek() != null && !peek().is(";") && !peek().is("}")) {
                    Token t = tokens.get(pos++);
                    if (t.is("{")) {
                        throw new SequenceException(t.line(), "unexpected '{' after " + name);
                    }
                    args.add(t.text());
                }
                return new Node.Command(line, name, List.copyOf(args));
            }
        }
    }
}
