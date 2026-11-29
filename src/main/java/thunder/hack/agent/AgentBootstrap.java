package thunder.hack.agent;

import java.lang.instrument.Instrumentation;

/**
 * Wejście dla agenta wstrzykiwanego do działającej gry (patrz {@code injector/src-agent}).
 *
 * <p>Agent ładuje ten jar w osobnym loaderze i woła {@link #start}: rozstrzygamy tu, czy klient
 * jest już w grze (uruchomiony jako normalny mod Fabric — wtedy hooki z mixinów są aktywne i nie
 * ma czego wstrzykiwać), czy też trzeba go jeszcze zaaplikować. Mieszanie się z klasami gry tutaj
 * byłoby zgadywaniem: hooki klienta to 81 klas mixinów (gombal.mixins.json), a mixin nie potrafi
 * dołożyć się do klasy, którą gra już wczytała.
 */
public final class AgentBootstrap {
    private AgentBootstrap() {
    }

    /**
     * @return stan wstrzyknięcia: {@code active} - klient siedzi w grze i jego hooki działają,
     * {@code missing} - klient jest tylko wczytany obok gry, hooki trzeba dopiero wnieść
     */
    public static String start(Instrumentation inst, ClassLoader client) {
        return hooksApplied(inst) ? "active" : "missing";
    }

    /**
     * Czy jakakolwiek klasa gry nosi interfejs z pakietu mixinów tego klienta - to dowód, że mixin
     * naprawdę się zaaplikował (samo istnienie klasy mixina w jarze nic nie znaczy).
     */
    private static boolean hooksApplied(Instrumentation inst) {
        for (Class<?> c : inst.getAllLoadedClasses()) {
            for (Class<?> i : c.getInterfaces()) {
                if (i.getName().startsWith("thunder.hack.injection.")) return true;
            }
        }
        return false;
    }
}
