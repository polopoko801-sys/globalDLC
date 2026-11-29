package thunder.hack.market.setting;

/**
 * W BK zapis configu przy przeciąganiu suwaka był odraczany do puszczenia myszy. Tutaj zapisujemy od
 * razu - profile AutoMarketu są małe, a odroczony zapis wymagałby drugiego systemu kolejkowania.
 */
public final class GuiSaveBatch {
    private GuiSaveBatch() {
    }

    public static boolean isEditing() {
        return false;
    }

    public static boolean defer(Object key, Runnable write) {
        return false;
    }
}
