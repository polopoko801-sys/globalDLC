package thunder.hack.market.util;

/**
 * W BK AutoMarket odpuszczał pracy, kiedy AutoLeave chował itemy (stashing). Nasz AutoLeave nie ma
 * takiego trybu, więc rynek nigdy nie jest wstrzymywany z tego powodu - metoda zostaje, bo kod
 * przeniesiony z BK ją woła.
 */
public final class AutoLeave {
    public static boolean isStashing() {
        return false;
    }

    private AutoLeave() {
    }
}
