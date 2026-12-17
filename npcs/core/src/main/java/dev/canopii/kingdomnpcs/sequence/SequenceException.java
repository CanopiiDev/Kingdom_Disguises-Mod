package dev.canopii.kingdomnpcs.sequence;

/** A parse or runtime error in a sequence, with its line number. */
public final class SequenceException extends RuntimeException {

    private final int line;

    public SequenceException(int line, String message) {
        super("line " + line + ": " + message);
        this.line = line;
    }

    public int line() {
        return line;
    }
}
