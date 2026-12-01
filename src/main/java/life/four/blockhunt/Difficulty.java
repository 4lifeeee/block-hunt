package life.four.blockhunt;

import java.util.Locale;

public enum Difficulty {
    EASY, NORMAL, HARD, EXTREME, MIXED;

    public static Difficulty parse(String value) {
        return value == null ? NORMAL : valueOf(value.toUpperCase(Locale.ROOT));
    }

    public Difficulty next() {
        Difficulty[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
