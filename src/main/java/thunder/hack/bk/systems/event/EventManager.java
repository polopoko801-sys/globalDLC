package thunder.hack.bk.systems.event;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * BK's event bus, small: subscribers are objects with {@code EventListener<SomeEvent>} fields (BK's style);
 * {@link #post} hands an event to every such field whose type argument matches it.
 */
public final class EventManager {
    private record Hook(Object owner, EventListener<Event> listener, Class<?> type) {
    }

    private final List<Hook> hooks = new CopyOnWriteArrayList<>();

    @SuppressWarnings("unchecked")
    public void subscribe(Object owner) {
        unsubscribe(owner);
        for (Class<?> c = owner.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!EventListener.class.isAssignableFrom(f.getType())) continue;
                Type g = f.getGenericType();
                if (!(g instanceof ParameterizedType p) || !(p.getActualTypeArguments()[0] instanceof Class<?> type))
                    continue;
                try {
                    f.setAccessible(true);
                    Object l = f.get(owner);
                    if (l != null) hooks.add(new Hook(owner, (EventListener<Event>) l, type));
                } catch (IllegalAccessException ignored) {
                }
            }
        }
    }

    public void unsubscribe(Object owner) {
        hooks.removeIf(h -> h.owner() == owner);
    }

    public <T extends Event> T post(T event) {
        for (Hook h : hooks) {
            if (!h.type().isInstance(event)) continue;
            try {
                h.listener().onEvent(event);
            } catch (Exception e) {
                thunder.hack.bk.BKClientInit.LOGGER.warn("BK event handler failed", e);
            }
        }
        return event;
    }
}
