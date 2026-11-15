package thunder.hack.bk.utility.game;

/**
 * String obfuscation utility.
 * Strings are encoded at build time using XS#e(String) and decoded at runtime using XS#d(String).
 */
public final class XS {

    // Key material \u2014 each byte is XORed with the corresponding char of XS.class.getName()
    // at class-init time, so no plaintext key ever appears as a literal in the constant pool.
    private static final byte K0 = (byte) 0x26;
    private static final byte K1 = (byte) 0x2E;
    private static final byte K2 = (byte) 0x35;
    private static final byte K3 = (byte) 0x42;
    private static final byte K4 = (byte) 0x0B;
    private static final byte K5 = (byte) 0x0E;
    private static final byte K6 = (byte) 0x0D;
    private static final byte K7 = (byte) 0x18;
    private static final byte K8 = (byte) 0x5B;
    private static final byte K9 = (byte) 0x55;
    private static final byte KA = (byte) 0x5C;
    private static final byte KB = (byte) 0x42;

    private static final byte[] KEY;

    static {
        // Must stay stable after obfuscation; encoded constants were generated with this seed.
        // Encoded constants came from the BK source package; keep that seed stable after relocation.
        byte[] n = "dev.bkclient.utility.game.XS".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] stored = { K0, K1, K2, K3, K4, K5, K6, K7, K8, K9, KA, KB };
        KEY = new byte[stored.length];
        for (int i = 0; i < stored.length; i++) {
            KEY[i] = (byte) (stored[i] ^ n[i % n.length]);
        }
    }

    // An earlier build seeded the key with the relocated package name, so every constant decoded to garbage - and
    // some of that garbage was written to disk (folder names, JSON keys). The old key is kept to read it back.
    private static final byte[] LEGACY_KEY;
    /** new (correct) text -> what the same constant decoded to with the legacy key */
    private static final java.util.Map<String, String> LEGACY = new java.util.concurrent.ConcurrentHashMap<>();

    static {
        byte[] n = "thunder.hack.bk.utility.game.XS".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] stored = { K0, K1, K2, K3, K4, K5, K6, K7, K8, K9, KA, KB };
        LEGACY_KEY = new byte[stored.length];
        for (int i = 0; i < stored.length; i++) LEGACY_KEY[i] = (byte) (stored[i] ^ n[i % n.length]);
    }

    /** What a constant used to decode to (the garbage an older build saved); the text itself when unknown. */
    public static String legacyOf(String decoded) {
        return LEGACY.getOrDefault(decoded, decoded);
    }

    public static java.util.Map<String, String> legacyMap() {
        return java.util.Collections.unmodifiableMap(LEGACY);
    }

    private static String xor(byte[] bytes, byte[] key) {
        byte[] result = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) result[i] = (byte) (bytes[i] ^ key[i % key.length]);
        return new String(result, java.nio.charset.StandardCharsets.UTF_8);
    }

    private XS() {}

    /**
     * Decode an obfuscated string encoded with XS#e(String).
     * Input is a hex string (2 chars per byte).
     */
    public static String d(String hex) {
        int len = hex.length();
        byte[] bytes = new byte[len / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) ((Character.digit(hex.charAt(i * 2), 16) << 4)
                    + Character.digit(hex.charAt(i * 2 + 1), 16));
        }
        String decoded = xor(bytes, KEY);
        String legacy = xor(bytes, LEGACY_KEY);
        if (!legacy.equals(decoded)) LEGACY.put(decoded, legacy);
        return decoded;
    }

    /**
     * Encode a plain string to a hex-encoded XOR-obfuscated form.
     * Used at build time to generate constants \u2014 not called at runtime in production.
     */
    public static String e(String plain) {
        byte[] bytes = plain.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] result = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            result[i] = (byte) (bytes[i] ^ KEY[i % KEY.length]);
        }
        StringBuilder sb = new StringBuilder(result.length * 2);
        for (byte b : result) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }
}

