package net.h2020.minestom.via;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 1.8 (protocol 47) login encryption and Mojang session authentication.
 *
 * <p>The legacy handshake is the vanilla RSA-1024 one: the server sends a server id, its X.509 public key and a
 * 4-byte verify token; the client answers with the shared secret and token RSA-encrypted. Both sides then switch
 * to AES/CFB8 with the shared secret as key and IV. The server hash is Minecraft's signed SHA-1 hex digest over
 * serverId + secret + publicKey; the session server's hasJoined response supplies the authenticated UUID/name.
 *
 * <p>Minestom's own online mode (Auth.Online) uses a modern X25519 exchange on its listener; Lattice runs the
 * backend listener offline and the via layer performs this 1.8 online check at the protocol-47 edge, then forwards
 * the authenticated profile UUID/name on the modern login start (Minestom's offline login uses the packet's
 * profileId verbatim).
 */
final class LegacyAuth {

    enum Mode { NONE, ONLINE, MOJANG }

    /** The default Mojang session server; tests point this at a loopback stub via -Dlattice.via.sessionServer. */
    static final String DEFAULT_SESSION_SERVER = "https://sessionserver.mojang.com";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile KeyPair serverKeyPair;

    private LegacyAuth() { }

    static Mode mode(ViaSettings s) {
        String raw = s.authMethod == null ? "" : s.authMethod.trim().toUpperCase(Locale.ROOT);
        Mode parsed = switch (raw) {
            case "ONLINE", "ACCOUNT", "REQUIRED", "TRUE" -> Mode.ONLINE;
            case "MOJANG" -> Mode.MOJANG;
            case "NONE", "OFFLINE", "FALSE", "" -> Mode.NONE;
            default -> Mode.NONE;
        };
        if (s.onlineMode && parsed == Mode.NONE) return Mode.ONLINE;
        return parsed;
    }

    /** True when the legacy endpoint must run the online-mode encryption/session handshake. */
    static boolean requiresOnline(ViaSettings s) {
        return mode(s) != Mode.NONE;
    }

    /** One shared 1024-bit RSA key pair, generated lazily on the first online login. */
    static KeyPair keyPair() {
        KeyPair kp = serverKeyPair;
        if (kp != null) return kp;
        synchronized (LegacyAuth.class) {
            if (serverKeyPair == null) {
                try {
                    KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
                    gen.initialize(1024, RANDOM);
                    serverKeyPair = gen.generateKeyPair();
                } catch (Exception e) {
                    throw new IllegalStateException("Cannot generate the 1.8 login RSA key pair", e);
                }
            }
            return serverKeyPair;
        }
    }

    static final class AuthException extends Exception {
        AuthException(String message) { super(message); }
        AuthException(String message, Throwable cause) { super(message, cause); }
    }

    /** Per-login challenge: the public key, verify token and the ciphers derived once the client answers. */
    static final class Challenge {
        final String serverId = "";
        final KeyPair keyPair;
        final byte[] publicKey;
        final byte[] verifyToken = new byte[4];

        Challenge() {
            this.keyPair = keyPair();
            this.publicKey = keyPair.getPublic().getEncoded();
            RANDOM.nextBytes(verifyToken);
        }

        byte[] sharedSecret;
        String serverHash;
        Cipher encrypt;
        Cipher decrypt;

        /** Completes the RSA exchange: decrypts secret+token, checks the token and derives the AES ciphers. */
        void complete(byte[] encryptedSecret, byte[] encryptedToken) throws AuthException {
            try {
                Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
                rsa.init(Cipher.DECRYPT_MODE, keyPair.getPrivate());
                byte[] token = rsa.doFinal(encryptedToken);
                if (!MessageDigest.isEqual(token, verifyToken))
                    throw new AuthException("Invalid verification token");
                byte[] secret = rsa.doFinal(encryptedSecret);
                if (secret.length != 16)
                    throw new AuthException("Invalid shared secret length " + secret.length);
                byte[] hash = sha1(serverId, secret, publicKey);
                sharedSecret = secret;
                serverHash = serverHashString(hash);
                encrypt = cipher(Cipher.ENCRYPT_MODE, secret);
                decrypt = cipher(Cipher.DECRYPT_MODE, secret);
            } catch (AuthException e) {
                throw e;
            } catch (Exception e) {
                throw new AuthException("Encryption failed", e);
            }
        }

        boolean ready() { return encrypt != null && decrypt != null; }
    }

    static byte[] sha1(String serverId, byte[] secret, byte[] publicKey) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        md.update(serverId.getBytes(StandardCharsets.ISO_8859_1));
        md.update(secret);
        md.update(publicKey);
        return md.digest();
    }

    /** Minecraft's server hash format: BigInteger hex of the SHA-1 digest, including a leading '-' when negative. */
    static String serverHashString(byte[] digest) {
        return new BigInteger(digest).toString(16);
    }

    static String serverHash(String serverId, byte[] secret, byte[] publicKey) throws Exception {
        return serverHashString(sha1(serverId, secret, publicKey));
    }

    static Cipher cipher(int mode, byte[] secret) throws Exception {
        Cipher c = Cipher.getInstance("AES/CFB8/NoPadding");
        SecretKeySpec key = new SecretKeySpec(secret, "AES");
        c.init(mode, key, new IvParameterSpec(secret));
        return c;
    }

    record Property(String name, String value, String signature) { }

    record SessionProfile(UUID uuid, String name, List<Property> properties) { }

    /** The session server URL base (overridable for tests with -Dlattice.via.sessionServer=http://127.0.0.1:port). */
    static String sessionServer() {
        String prop = System.getProperty("lattice.via.sessionServer");
        String base = prop == null || prop.isBlank() ? DEFAULT_SESSION_SERVER : prop.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base;
    }

    /**
     * Verify a Mojang session with hasJoined?username=&serverId=. Returns the authenticated profile or throws
     * AuthException for 204/invalid/network errors.
     */
    static SessionProfile verifySession(String username, String serverHash) throws AuthException {
        return verifySession(username, serverHash, sessionServer());
    }

    static SessionProfile verifySession(String username, String serverHash, String base) throws AuthException {
        HttpURLConnection conn = null;
        try {
            String url = base + "/session/minecraft/hasJoined?username="
                    + URLEncoder.encode(username, StandardCharsets.UTF_8)
                    + "&serverId=" + URLEncoder.encode(serverHash, StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "LatticeVia/1.8");
            int status = conn.getResponseCode();
            if (status != 200) throw new AuthException("Failed to verify username (HTTP " + status + ")");
            String body;
            try (InputStream in = conn.getInputStream()) {
                body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (body == null || body.isBlank()) throw new AuthException("Empty session response");
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            JsonElement idEl = json.get("id");
            JsonElement nameEl = json.get("name");
            if (idEl == null || nameEl == null) throw new AuthException("Invalid session response");
            UUID uuid = parseUuid(idEl.getAsString());
            String name = nameEl.getAsString();
            List<Property> props = new ArrayList<Property>();
            JsonElement propsEl = json.get("properties");
            if (propsEl != null && propsEl.isJsonArray()) {
                JsonArray arr = propsEl.getAsJsonArray();
                for (JsonElement el : arr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    String pname = o.has("name") ? o.get("name").getAsString() : "";
                    String pvalue = o.has("value") ? o.get("value").getAsString() : "";
                    String psig = o.has("signature") ? o.get("signature").getAsString() : null;
                    props.add(new Property(pname, pvalue, psig));
                }
            }
            return new SessionProfile(uuid, name, props);
        } catch (AuthException e) {
            throw e;
        } catch (Exception e) {
            throw new AuthException("Failed to contact Mojang session servers", e);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static UUID parseUuid(String raw) {
        String s = raw.trim();
        if (s.indexOf('-') < 0 && s.length() == 32) {
            s = s.substring(0, 8) + "-" + s.substring(8, 12) + "-" + s.substring(12, 16) + "-"
                    + s.substring(16, 20) + "-" + s.substring(20);
        }
        return UUID.fromString(s);
    }
}
