package thunder.hack.utility.render;

/** BK's {@code IHook}: one deferred call that a limiter may run a fixed number of times per second. */
@FunctionalInterface
public interface IHook {
    void execute();
}
