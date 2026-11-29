package thunder.hack.market.util;

/**
 * Obfuscated string constants.
 * Encoded values are decoded at runtime via XS.d().
 */
public final class ClientConstants {
    private ClientConstants() {}

    public static final String POST_URL = "https://changeme.net/mods/api/cfg/post";
    public static final String BASE_URL = "https://changeme.net/mods/api/cfg/";
    public static final String HEARTBEAT_URL = "https://changeme.net/mods/api/client/heartbeat";
    // BKGZ1:
    public static final String GZIP_PREFIX = "BKGZ1:";
    // BK-Client-Config-Protection-Key-2026
    public static final String XOR_KEY_VAL = "BK-Client-Config-Protection-Key-2026";
    // text/plain
    public static final String CONTENT_TYPE = "text/plain";
    // User-Agent
    public static final String USER_AGENT_HDR = "User-Agent";
    // BK-Client/
    public static final String USER_AGENT_VAL = "BK-Client/";
    // key
    public static final String JSON_KEY_FIELD = "key";
    // deletionKey
    public static final String JSON_DEL_KEY = "deletionKey";
    // Deletion-Key
    public static final String HTTP_DEL_HDR = "Deletion-Key";
    // X-BK-Client-Id
    public static final String CLIENT_ID_HDR = "X-BK-Client-Id";
    // X-BK-Client-Variant
    public static final String CLIENT_VARIANT_HDR = "X-BK-Client-Variant";
    // X-BK-Minecraft-Version
    public static final String CLIENT_MC_VERSION_HDR = "X-BK-Minecraft-Version";
    // application/json
    public static final String JSON_CONTENT_TYPE = "application/json";
    // BK-Client-Telemetry-Salt-2026
    public static final String TELEMETRY_SALT = "BK-Client-Telemetry-Salt-2026";
    public static final String CLIENT_VARIANT = "full";

    // auto_market_configs
    public static final String DIR_NAME = "auto_market_configs";
    // name
    public static final String JSON_NAME = "name";
    // date
    public static final String JSON_DATE = "date";
    // server
    public static final String JSON_SERVER = "server";
    // favicon
    public static final String JSON_FAVICON = "favicon";
    public static final String JSON_SETTINGS = "favicon";
    // Nieznany
    public static final String DEFAULT_SERVER = "Nieznany";
    // BK-
    public static final String CLOUD_PREFIX = "BK-";
    // -BURN-
    public static final String BURN_SEP = "-BURN-";
    // /wystaw {quantity} {price}
    public static final String DEFAULT_SELL_CMD = "/wystaw {quantity} {price}";
    // /ah
    public static final String DEFAULT_MARKET_CMD = "/ah";
    // najnowsz
    public static final String DEFAULT_SORT_KW = "najnowsz";

    // potwierdz
    public static final String KW_POTWIERDZ1 = "potwierdz";
    // potwierd\u017A
    public static final String KW_POTWIERDZ2 = "potwierd\u017A";
    // confirm
    public static final String KW_CONFIRM = "confirm";
    // zakup produkt
    public static final String KW_ZAKUP = "zakup produkt";
    // potwierdzanie
    public static final String KW_POTWIERDZANIE = "potwierdzanie";
    // na pewno
    public static final String KW_NA_PEWNO = "na pewno";
    // sure
    public static final String KW_SURE = "sure";
    // anuluj
    public static final String KW_ANULUJ = "anuluj";
    // cancel
    public static final String KW_CANCEL = "cancel";

    // kupiles przedmiot
    public static final String KW_KUPILES1 = "kupiles przedmiot";
    // kupi\u0142e\u015B przedmiot
    public static final String KW_KUPILES2 = "kupi\u0142e\u015B przedmiot";
    // pomyslnie zakupiles
    public static final String KW_POMYSLNIE1 = "pomyslnie zakupiles";
    // pomy\u015Blnie zakupi\u0142e\u015B
    public static final String KW_POMYSLNIE2 = "pomy\u015Blnie zakupi\u0142e\u015B";
    // zakupiono przedmiot
    public static final String KW_ZAKUPIONO1 = "zakupiono przedmiot";
    // sukces
    public static final String KW_SUKCES = "sukces";
    // zakupiono produkt
    public static final String KW_ZAKUPIONO2 = "zakupiono produkt";
    // bought item
    public static final String KW_BOUGHT = "bought item";
    // gratulacj
    public static final String KW_GRATULACJ = "gratulacj";

    // nie jest juz dostepny
    public static final String KW_NIEDOSTEPNY1 = "nie jest juz dostepny";
    // nie jest ju\u017C dost\u0119pny
    public static final String KW_NIEDOSTEPNY2 = "nie jest ju\u017C dost\u0119pny";
    // juz sprzedany
    public static final String KW_SPRZEDANY1 = "juz sprzedany";
    // ju\u017C sprzedany
    public static final String KW_SPRZEDANY2 = "ju\u017C sprzedany";
    // sprzedany
    public static final String KW_SPRZEDANY3 = "sprzedany";
    // juz kupiony
    public static final String KW_KUPIONY1 = "juz kupiony";
    // ju\u017C kupiony
    public static final String KW_KUPIONY2 = "ju\u017C kupiony";
    // already sold
    public static final String KW_ALREADY_SOLD = "already sold";
    // already bought
    public static final String KW_ALREADY_BOUGHT = "already bought";
    // produkt ten zostal juz
    public static final String KW_PRODUKT1 = "produkt ten zostal juz";
    // produkt ten zosta\u0142 ju\u017C
    public static final String KW_PRODUKT2 = "produkt ten zosta\u0142 ju\u017C";
    // przedmiot zostal juz sprzedany
    public static final String KW_PRZEDMIOT1 = "przedmiot zostal juz sprzedany";
    // przedmiot zosta\u0142 ju\u017C sprzedany
    public static final String KW_PRZEDMIOT2 = "przedmiot zosta\u0142 ju\u017C sprzedany";
    // usuni\u0119t
    public static final String KW_USUNIETO = "usuni\u0119t";
    // wygasl
    public static final String KW_WYGASL1 = "wygasl";
    // wygas\u0142
    public static final String KW_WYGASL2 = "wygas\u0142";
    // expired
    public static final String KW_EXPIRED = "expired";

    // nie masz tyle
    public static final String KW_BRAK1 = "nie masz tyle";
    // brak \u015Brodk\u00F3w
    public static final String KW_BRAK2 = "brak \u015Brodk\u00F3w";
    // nie posiadasz
    public static final String KW_BRAK3 = "nie posiadasz";
    // nie stac cie
    public static final String KW_BRAK4 = "nie stac cie";
    // nie sta\u0107 ci\u0119
    public static final String KW_BRAK5 = "nie sta\u0107 ci\u0119";
    // no money
    public static final String KW_NO_MONEY = "no money";
    // insufficient funds
    public static final String KW_INSUF = "insufficient funds";

    // rynek
    public static final String TITLE_RYNEK = "rynek";
    // aukcj
    public static final String TITLE_AUKCJ = "aukcj";
    // ah
    public static final String TITLE_AH = "ah";
    // market
    public static final String TITLE_MARKET = "market";
    // itemy
    public static final String TITLE_ITEMY = "itemy";
    // auction
    public static final String TITLE_AUCTION = "auction";
    // search
    public static final String TITLE_SEARCH = "search";
    // exchange
    public static final String TITLE_EXCHANGE = "exchange";

    // anarchia.gg
    public static final String ANARCHIA_GG = "anarchia.gg";
    // anarchia.pl
    public static final String ANARCHIA_PL = "anarchia.pl";
    // anarchia
    public static final String ANARCHIA = "anarchia";

    // zakupion
    public static final String KW_ZAKUPION = "zakupion";
    // pomysln
    public static final String KW_POMYSLN = "pomysln";
    // juz sprzedan
    public static final String KW_JUZ_SPRZEDAN = "juz sprzedan";
    // prawdopodobnie
    public static final String KW_PRAWDOPODOBNIE = "prawdopodobnie";
    // error
    public static final String KW_ERROR = "error";
    // b\u0142\u0105d
    public static final String KW_BLAD_PL = "b\u0142\u0105d";

    // Auto-Market
    public static final String LABEL_AUTO_MARKET = "Auto-Market";
    // Auto-Reconnect
    public static final String LABEL_AUTO_RECONNECT = "Auto-Reconnect";

    // sprzedany
    public static final String KW_SPRZEDANY_BASE = "sprzedany";
    // bought
    public static final String KW_BOUGHT_BASE = "bought";
    // zarobek
    public static final String KW_ZAROBEK = "zarobek";
    // sprzedales
    public static final String KW_SPRZEDALES = "sprzedales";
    // sprzedano
    public static final String KW_SPRZEDANO = "sprzedano";
    // usun
    public static final String KW_USUN = "usun";

    // AGGRESSIVE
    public static final String MODE_AGGRESSIVE = "AGGRESSIVE";
    // NORMAL
    public static final String MODE_NORMAL = "NORMAL";

    // Najnowsze
    public static final String KW_NAJNOWSZE = "Najnowsze";
    // minecraft (namespace only, no colon)
    public static final String MINECRAFT_NS = "minecraft (namespace only, no colon)";

    // (\d+)/(\d+)
    public static final String PAGE_REGEX = "(\\d+)/(\\d+)";
    // nowsze
    public static final String SORT_KW_NOWSZE = "nowsze";
    // BK Client
    public static final String CHAT_PREFIX = "BK Client";

    // minecraft:
    public static final String MINECRAFT_PFX = "minecraft:";
    // koszt
    public static final String SCANNER_KOSZT = "koszt";
    // cena
    public static final String SCANNER_CENA = "cena";
    // wystawi\u0142
    public static final String SCANNER_WYSTAWIL1 = "wystawi\u0142";
    // wystawil
    public static final String SCANNER_WYSTAWIL2 = "wystawil";
    // wystawiono przez
    public static final String SCANNER_WYSTAWIONO = "wystawiono przez";
    // mld
    public static final String SCANNER_MLD = "mld";
}

