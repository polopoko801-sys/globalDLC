package thunder.hack.market.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.BooleanSupplier;
import thunder.hack.market.setting.SettingsContainer;
import thunder.hack.market.setting.impl.AbstractSetting;
import thunder.hack.market.util.Animation;
import thunder.hack.market.util.Easing;
import thunder.hack.market.util.SpriteAnimationPlayer;
import org.jetbrains.annotations.NotNull;

public class ModeSetting extends AbstractSetting {
   private final List<ModeSetting.Value> values = new ArrayList<>();
   private ModeSetting.Value value;

   public ModeSetting(@NotNull SettingsContainer parent, String name, String description, @NotNull BooleanSupplier hideCondition) {
      super(parent, name, hideCondition);
   }

   public ModeSetting(@NotNull SettingsContainer parent, String name, @NotNull BooleanSupplier hideCondition) {
      super(parent, name, hideCondition);
   }

   public ModeSetting(@NotNull SettingsContainer parent, String name, String description) {
      super(parent, name);
   }

   public ModeSetting(@NotNull SettingsContainer parent, String name) {
      super(parent, name);
   }

   public void addMode(ModeSetting.Value mode) {
      this.values.add(mode);
      if (this.value == null) {
         this.value = mode;
      }
   }

   public boolean is(ModeSetting.Value otherValue) {
      return this.value == otherValue;
   }

   @Override
   public JsonElement save() {
      return new JsonPrimitive(this.value.getName());
   }

   public ModeSetting.Value getRandomEnabledElement() {
      List<ModeSetting.Value> enableValue = this.values.stream().filter(ModeSetting.Value::isSelected).toList();
      if (!enableValue.isEmpty()) {
         Random random = new Random();
         return enableValue.get(random.nextInt(enableValue.size()));
      } else {
         return null;
      }
   }

   @Override
   public void load(JsonElement element) {
      String name = element.getAsString();

      for (ModeSetting.Value value : this.values) {
         if (value.getName().equalsIgnoreCase(name)) {
            this.value = value;
            break;
         }
      }
   }

   public List<ModeSetting.Value> getValues() {
      return this.values;
   }

   public ModeSetting.Value getValue() {
      return this.value;
   }

   public void setValue(ModeSetting.Value value) {
      this.value = value;
   }

   public static class Value {
      private final ModeSetting parent;
      private final String name;
      private final String description;
      private final Animation hoverAnimation = new Animation(300L, Easing.FIGMA_EASE_IN_OUT);
      private final Animation activeAnimation = new Animation(300L, Easing.FIGMA_EASE_IN_OUT);
      private final BooleanSupplier hideCondition;
      private SpriteAnimationPlayer enableSpriteAnimation;
      private SpriteAnimationPlayer disableSpriteAnimation;
      private SpriteAnimationPlayer currentSpriteAnimation;
      private boolean lastState;

      public Value(ModeSetting parent, String name) {
         this(parent, name, "", () -> false);
      }

      public Value(ModeSetting parent, String name, String description) {
         this(parent, name, description, () -> false);
      }

      public Value(ModeSetting parent, String name, String description, BooleanSupplier hideCondition) {
         this.parent = parent;
         this.name = name;
         this.description = description;
         this.hideCondition = hideCondition;
         parent.addMode(this);
      }

      public boolean isHidden() {
         return this.hideCondition != null && this.hideCondition.getAsBoolean();
      }

      public ModeSetting.Value select() {
         this.parent.setValue(this);
         return this;
      }

      public boolean isSelected() {
         return this.parent.getValue() == this;
      }

      @Override
      public String toString() {
         return this.name;
      }

      @Override
      public boolean equals(Object obj) {
         if (obj == this) {
            return true;
         } else if (obj != null && obj.getClass() == this.getClass()) {
            ModeSetting.Value that = (ModeSetting.Value)obj;
            return Objects.equals(this.parent, that.parent) && Objects.equals(this.name, that.name) && Objects.equals(this.description, that.description);
         } else {
            return false;
         }
      }

      @Override
      public int hashCode() {
         return Objects.hash(this.parent, this.name, this.description);
      }

      public void setEnableSpriteAnimation(SpriteAnimationPlayer enableSpriteAnimation) {
         this.enableSpriteAnimation = enableSpriteAnimation;
      }

      public void setDisableSpriteAnimation(SpriteAnimationPlayer disableSpriteAnimation) {
         this.disableSpriteAnimation = disableSpriteAnimation;
      }

      public void setCurrentSpriteAnimation(SpriteAnimationPlayer currentSpriteAnimation) {
         this.currentSpriteAnimation = currentSpriteAnimation;
      }

      public void setLastState(boolean lastState) {
         this.lastState = lastState;
      }

      public ModeSetting getParent() {
         return this.parent;
      }

      public String getName() {
         return this.name;
      }

      public String getDescription() {
         return this.description;
      }

      public Animation getHoverAnimation() {
         return this.hoverAnimation;
      }

      public Animation getActiveAnimation() {
         return this.activeAnimation;
      }

      public BooleanSupplier getHideCondition() {
         return this.hideCondition;
      }

      public SpriteAnimationPlayer getEnableSpriteAnimation() {
         return this.enableSpriteAnimation;
      }

      public SpriteAnimationPlayer getDisableSpriteAnimation() {
         return this.disableSpriteAnimation;
      }

      public SpriteAnimationPlayer getCurrentSpriteAnimation() {
         return this.currentSpriteAnimation;
      }

      public boolean isLastState() {
         return this.lastState;
      }
   }
}
