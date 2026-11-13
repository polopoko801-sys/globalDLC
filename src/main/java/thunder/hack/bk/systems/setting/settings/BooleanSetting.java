package thunder.hack.bk.systems.setting.settings;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import java.util.function.BooleanSupplier;
import thunder.hack.bk.systems.setting.SettingsContainer;
import thunder.hack.bk.systems.setting.impl.AbstractSetting;
import thunder.hack.bk.utility.interfaces.Toggleable;
import org.jetbrains.annotations.NotNull;

public class BooleanSetting extends AbstractSetting implements Toggleable {
   private boolean enabled;
   private boolean controlHidden;

   /** Retain the legacy config key while presenting its value through a selector. */
   public void hideControl() { this.controlHidden = true; }

   @Override
   public BooleanSupplier getHideCondition() {
      return this.controlHidden ? () -> true : super.getHideCondition();
   }

   public BooleanSetting(@NotNull SettingsContainer parent, String name, String description, @NotNull BooleanSupplier hideCondition) {
      super(parent, name, hideCondition);
   }

   public BooleanSetting(@NotNull SettingsContainer parent, String name, @NotNull BooleanSupplier hideCondition) {
      super(parent, name, hideCondition);
   }

   public BooleanSetting(@NotNull SettingsContainer parent, String name, String description) {
      super(parent, name);
   }

   public BooleanSetting(@NotNull SettingsContainer parent, String name) {
      super(parent, name);
   }

   public BooleanSetting enabled(boolean enabled) {
      this.enabled = enabled;
      return this;
   }

   public BooleanSetting enable() {
      this.enabled = true;
      return this;
   }

   @Override
   public JsonElement save() {
      return new JsonPrimitive(this.enabled);
   }

   @Override
   public void load(JsonElement element) {
      this.setEnabled(element.getAsBoolean());
   }

   @Override
   public void toggle() {
      this.enabled = !this.enabled;
   }

   public void onEnable() {
   }

   public void onDisable() {
   }

   public boolean isEnabled() {
      return this.enabled;
   }

   public void setEnabled(boolean enabled) {
      this.enabled = enabled;
   }
}
