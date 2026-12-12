package thunder.hack.lyrics3d.utility.render.batching;

import thunder.hack.lyrics3d.gl.*;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;

public abstract class Batching {
   protected static Batching active;
   protected BufferBuilder builder;

   public Batching(GlFormat vertexFormat) {
      this.builder = Gl.begin(vertexFormat);
      active = this;
   }

   protected void build() {
      BuiltBuffer builtBuffer = this.builder.endNullable();
      if (builtBuffer != null) {
         Gl.draw(builtBuffer);
      }
   }

   public abstract void draw();

   public BufferBuilder getBuilder() {
      return this.builder;
   }

   public static Batching getActive() {
      return active;
   }
}
