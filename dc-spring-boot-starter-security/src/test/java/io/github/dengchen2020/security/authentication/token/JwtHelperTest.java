package io.github.dengchen2020.security.authentication.token;

import io.fusionauth.jwt.InvalidJWTException;
import io.fusionauth.jwt.InvalidJWTSignatureException;
import io.fusionauth.jwt.JWTExpiredException;
import io.fusionauth.jwt.JWTUnavailableForProcessingException;
import io.fusionauth.jwt.Signer;
import io.fusionauth.jwt.domain.Algorithm;
import io.fusionauth.jwt.domain.JWT;
import io.fusionauth.jwt.hmac.HMACSigner;
import io.fusionauth.jwt.hmac.HMACVerifier;
import io.github.dengchen2020.core.security.principal.Authentication;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class JwtHelperTest {

    private final JwtHelper jwtHelper = new JwtHelper("123456");

    @Test
    void encodeAndDecode() {
        long expiresIn = System.currentTimeMillis() + 3600_000;
        var authentication = Authentication.create("1");
        authentication.setAttribute("name", "xiaochen");
        var token = jwtHelper.encode(jwtHelper.create(expiresIn, "jti-1", "1").addClaim("payload", authentication));

        var parts = token.split("\\.");
        assertEquals(3, parts.length);
        var header = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        assertEquals("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", header);

        var jwt = jwtHelper.decode(token);
        assertFalse(jwt.isExpired());
        assertEquals("1", jwt.getString("sub"));
        assertEquals("jti-1", jwt.getString("jti"));
        assertEquals(expiresIn / 1000, Objects.requireNonNull(jwt.expiration).toEpochSecond());
        @SuppressWarnings("unchecked")
        var payload = (Map<String, Object>) jwt.getOtherClaims().get("payload");
        assertEquals("1", payload.get("userId"));
        @SuppressWarnings("unchecked")
        var attributes = (Map<String, Object>) payload.get("attributes");
        assertEquals("xiaochen", attributes.get("name"));
        assertEquals(Algorithm.HS256, Objects.requireNonNull(jwt.header).algorithm);
    }

    @Test
    void registeredClaimsRoundTrip() {
        var now = Instant.now();
        var jwt = new JWT()
                .setAudience(List.of("a", "b"))
                .setExpiration(now.plusSeconds(3600).atZone(ZoneOffset.UTC))
                .setIssuedAt(now.minusSeconds(60).atZone(ZoneOffset.UTC))
                .setIssuer("issuer")
                .setNotBefore(now.minusSeconds(30).atZone(ZoneOffset.UTC))
                .setSubject("1")
                .setUniqueId("jti-1");
        var token = jwtHelper.encode(jwt);
        var decoded = jwtHelper.decode(token);
        assertEquals(List.of("a", "b"), decoded.audience);
        assertEquals("issuer", decoded.issuer);
        assertEquals("1", decoded.subject);
        assertEquals("jti-1", decoded.uniqueId);
        assertEquals(now.minusSeconds(60).getEpochSecond(),
                Objects.requireNonNull(decoded.issuedAt).toEpochSecond());
        assertEquals(now.minusSeconds(30).getEpochSecond(),
                Objects.requireNonNull(decoded.notBefore).toEpochSecond());
        assertEquals(now.plusSeconds(3600).getEpochSecond(),
                Objects.requireNonNull(decoded.expiration).toEpochSecond());
    }

    @Test
    void standardClaimsViaAddClaim() {
        var now = Instant.now();
        var jwt = new JWT()
                .addClaim("aud", "aud-1")
                .addClaim("exp", now.plusSeconds(3600).getEpochSecond())
                .addClaim("iat", now.minusSeconds(60).getEpochSecond())
                .addClaim("iss", "issuer")
                .addClaim("jti", "jti-1")
                .addClaim("nbf", now.minusSeconds(30).getEpochSecond())
                .addClaim("sub", "1");
        var decoded = jwtHelper.decode(jwtHelper.encode(jwt));
        assertEquals("aud-1", decoded.audience);
        assertEquals("issuer", decoded.issuer);
        assertEquals("1", decoded.subject);
        assertEquals("jti-1", decoded.uniqueId);
        assertEquals(now.minusSeconds(60).getEpochSecond(),
                Objects.requireNonNull(decoded.issuedAt).toEpochSecond());
        assertEquals(now.minusSeconds(30).getEpochSecond(),
                Objects.requireNonNull(decoded.notBefore).toEpochSecond());
        assertEquals(now.plusSeconds(3600).getEpochSecond(),
                Objects.requireNonNull(decoded.expiration).toEpochSecond());
    }

    @Test
    void claimValueTypesRoundTrip() {
        var jwt = new JWT()
                .addClaim("flag", true)
                .addClaim("count", 5)
                .addClaim("text", "hello")
                .addClaim("list", List.of("a", "b"))
                .addClaim("map", Map.of("k", "v"));
        var decoded = jwtHelper.decode(jwtHelper.encode(jwt));
        assertEquals(true, decoded.getOtherClaims().get("flag"));
        assertEquals(5, ((Number) decoded.getOtherClaims().get("count")).intValue());
        assertEquals("hello", decoded.getOtherClaims().get("text"));
        assertEquals(List.of("a", "b"), decoded.getOtherClaims().get("list"));
        assertEquals(Map.of("k", "v"), decoded.getOtherClaims().get("map"));
    }

    @Test
    void highPrecisionDecimalRoundTrip() {
        var value = new BigDecimal("0.123456789012345678901");
        var jwt = new JWT().addClaim("payload", Map.of("d", value));
        var decoded = jwtHelper.decode(jwtHelper.encode(jwt));
        @SuppressWarnings("unchecked")
        var payload = (Map<String, Object>) decoded.getOtherClaims().get("payload");
        assertEquals(value, payload.get("d"));
    }

    @Test
    void hmacAlgorithms() {
        record Case(HMACSigner signer, String alg) {
        }
        var cases = List.of(
                new Case(HMACSigner.newSHA256Signer("123456"), "HS256"),
                new Case(HMACSigner.newSHA384Signer("123456"), "HS384"),
                new Case(HMACSigner.newSHA512Signer("123456"), "HS512"));
        for (var c : cases) {
            var helper = new JwtHelper(c.signer(), HMACVerifier.newVerifier("123456"));
            var token = helper.encode(helper.create(System.currentTimeMillis() + 60_000, "jti-1", "1"));
            var header = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
            assertTrue(header.contains("\"alg\":\"" + c.alg() + "\""), header);
            assertEquals("1", helper.decode(token).getString("sub"));
        }
    }

    @Test
    void customSignerWithKid() {
        var signer = new Signer() {
            @Override
            public Algorithm getAlgorithm() {
                return Algorithm.HS256;
            }

            @Override
            public String getKid() {
                return "kid-1";
            }

            @Override
            public byte[] sign(String content) {
                return HMACSigner.newSHA256Signer("123456").sign(content);
            }
        };
        var helper = new JwtHelper(signer, HMACVerifier.newVerifier("123456"));
        var token = helper.encode(helper.create(System.currentTimeMillis() + 60_000, "jti-1", "1"));
        var header = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
        assertTrue(header.contains("\"alg\":\"HS256\""), header);
        assertTrue(header.contains("\"kid\":\"kid-1\""), header);
        var decoded = helper.decode(token);
        assertEquals("kid-1", Objects.requireNonNull(decoded.header).getString("kid"));
    }

    @Test
    void expiredTokenThrows() {
        var token = jwtHelper.encode(jwtHelper.create(System.currentTimeMillis() - 1000));
        assertThrows(JWTExpiredException.class, () -> jwtHelper.decode(token));
    }

    @Test
    void notBeforeFutureThrows() {
        var jwt = new JWT().setNotBefore(Instant.now().plusSeconds(60).atZone(ZoneOffset.UTC));
        var token = jwtHelper.encode(jwt);
        assertThrows(JWTUnavailableForProcessingException.class, () -> jwtHelper.decode(token));
    }

    @Test
    void invalidSignatureThrows() {
        var token = jwtHelper.encode(jwtHelper.create(System.currentTimeMillis() + 60_000, "jti-1", "1"));
        assertThrows(InvalidJWTSignatureException.class, () -> new JwtHelper("other").decode(token));

        var parts = token.split("\\.");
        var forgedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"2\"}".getBytes(StandardCharsets.UTF_8));
        assertThrows(InvalidJWTSignatureException.class,
                () -> jwtHelper.decode(parts[0] + "." + forgedPayload + "." + parts[2]));
    }

    @Test
    void malformedTokenThrows() {
        assertThrows(InvalidJWTException.class, () -> jwtHelper.decode("abc"));
        assertThrows(InvalidJWTException.class, () -> jwtHelper.decode("a.b.c"));

        var header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        var payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"1\"}".getBytes(StandardCharsets.UTF_8));
        assertThrows(InvalidJWTException.class, () -> jwtHelper.decode(header + "." + payload + "."));

        var badAlgHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"FOO\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        assertThrows(InvalidJWTException.class, () -> jwtHelper.decode(badAlgHeader + "." + payload + "."));
    }

    @Test
    void nullClaimValuesPreserved() {
        var map = new HashMap<String, Object>();
        map.put("a", null);
        map.put("b", 1);
        var list = new ArrayList<>();
        list.add("x");
        list.add(null);
        var jwt = new JWT().addClaim("payload", map).addClaim("list", list);
        var decoded = jwtHelper.decode(jwtHelper.encode(jwt));
        @SuppressWarnings("unchecked")
        var payload = (Map<String, Object>) decoded.getOtherClaims().get("payload");
        assertTrue(payload.containsKey("a"));
        assertNull(payload.get("a"));
        assertEquals(1, ((Number) payload.get("b")).intValue());
        @SuppressWarnings("unchecked")
        var decodedList = (List<Object>) decoded.getOtherClaims().get("list");
        assertEquals(2, decodedList.size());
        assertNull(decodedList.get(1));
    }

    @Test
    void decodeCompatibilityEdges() {
        var future = System.currentTimeMillis() / 1000 + 3600;
        var floatExp = jwtHelper.decode(craftToken("{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"exp\":" + future + ".9}"));
        assertEquals(Instant.ofEpochSecond(future), Objects.requireNonNull(floatExp.expiration).toInstant());

        var nullClaims = jwtHelper.decode(craftToken("{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                "{\"exp\":\"\",\"sub\":123,\"payload\":null}"));
        assertNull(nullClaims.expiration);
        assertEquals("123", nullClaims.subject);
        assertTrue(nullClaims.getOtherClaims().containsKey("payload"));
        assertNull(nullClaims.getOtherClaims().get("payload"));

        var numericTyp = jwtHelper.decode(craftToken("{\"alg\":\"HS256\",\"typ\":123}", "{\"sub\":\"1\"}"));
        assertEquals("123", Objects.requireNonNull(numericTyp.header).type);
    }

    private String craftToken(String headerJson, String payloadJson) {
        var encoder = Base64.getUrlEncoder().withoutPadding();
        var content = encoder.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        return content + "." + encoder.encodeToString(HMACSigner.newSHA256Signer("123456").sign(content));
    }

    @Test
    void toStringReturnsPayloadJson() {
        var jwt = new JWT()
                .setExpiration(Instant.now().plusSeconds(60).atZone(ZoneId.systemDefault()))
                .setSubject("1")
                .setUniqueId("jti-1");
        var token = jwtHelper.encode(jwt);
        var json = jwtHelper.decode(token).toString();
        assertTrue(json.contains("\"sub\" : \"1\""), json);
        assertTrue(json.contains("\"jti\" : \"jti-1\""), json);
        assertTrue(json.contains("\"exp\" : "), json);
    }

}
