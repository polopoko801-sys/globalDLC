package thunder.hack.market.util;

import net.minecraft.text.Text;
import thunder.hack.features.cmd.Command;

/** Czat klienta: komunikaty AutoMarketu idą tym samym kanałem, co reszta komend klienta. */
public final class MessageUtility {
    public static void info(Text text) {
        Command.sendMessage(text.getString());
    }

    public static void info(String text) {
        Command.sendMessage(text);
    }

    public static void error(Text text) {
        Command.sendMessage(text.getString());
    }

    public static void error(String text) {
        Command.sendMessage(text);
    }

    public static void warn(Text text) {
        Command.sendMessage(text.getString());
    }

    public static void success(Text text) {
        Command.sendMessage(text.getString());
    }

    private MessageUtility() {
    }
}
