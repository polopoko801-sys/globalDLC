package thunder.hack.lyrics3d.framework.msdf;

import com.google.gson.Gson;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.stream.Collectors;
import thunder.hack.lyrics3d.Lyrics3DClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

public final class ResourceProvider {
   private static final ResourceManager RESOURCE_MANAGER = MinecraftClient.getInstance().getResourceManager();
   private static final Gson GSON = new Gson();

   public static Identifier getShaderIdentifier(String name) {
      return Lyrics3DClient.id("core/" + name);
   }

   public static <T> T fromJsonToInstance(Identifier identifier, Class<T> clazz) {
      return (T)GSON.fromJson(toString(identifier), clazz);
   }

   public static String toString(Identifier identifier) {
      return toString(identifier, "\n");
   }

   public static String toString(Identifier identifier, String delimiter) {
      try (
         InputStream inputStream = RESOURCE_MANAGER.open(identifier);
         BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
      ) {
         return reader.lines().collect(Collectors.joining(delimiter));
      } catch (IOException var10) {
         throw new RuntimeException(var10);
      }
   }
}
