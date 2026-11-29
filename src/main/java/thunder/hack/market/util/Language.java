package thunder.hack.market.util;


public enum Language {
   EN_US("en_us"),
   RU_RU("ru_ru"),
   UK_UA("uk_ua"),
   PL_PL("pl_pl");

   private final String code;

   Language(String code) {
      this.code = code;
   }

   public String getCode() {
      return this.code;
   }
}
