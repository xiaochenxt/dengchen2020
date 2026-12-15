package io.github.dengchen2020.security.authentication.token;

import io.fusionauth.jwt.InvalidJWTException;
import io.fusionauth.jwt.JWTExpiredException;
import io.fusionauth.jwt.JWTUnavailableForProcessingException;
import io.fusionauth.jwt.MissingVerifierException;
import io.fusionauth.jwt.Signer;
import io.fusionauth.jwt.Verifier;
import io.fusionauth.jwt.domain.Algorithm;
import io.fusionauth.jwt.domain.Header;
import io.fusionauth.jwt.domain.JWT;
import io.fusionauth.jwt.hmac.HMACSigner;
import io.fusionauth.jwt.hmac.HMACVerifier;
import io.github.dengchen2020.core.utils.JsonHelper;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;

/**
 * JWT工具
 *
 * @author xiaochen
 * @since 2023/3/30
 */
public class JwtHelper {

    private final Signer signer;

    private final Verifier verifier;

    public JwtHelper(String secret) {
        this(HMACSigner.newSHA256Signer(secret), HMACVerifier.newVerifier(secret));
    }

    public JwtHelper(Signer signer, Verifier verifier) {
        this.signer = signer;
        this.verifier = verifier;
    }

    /**
     * 编码JWT
     *
     * @param jwt {@link JWT}
     * @return JWT字符串
     */
    public String encode(JWT jwt) {
        return JWTEncoder.encode(jwt, signer);
    }

    /**
     * 解码JWT，如果过期则抛出{@link JWTExpiredException}异常
     *
     * @param token JWT字符串
     * @return {@link JWT}
     */
    public JWT decode(String token) {
        return JWTDecoder.decode(token, verifier);
    }

    /**
     * 创建Token
     *
     * @param timestamp 过期时间（时间戳）
     * @return {@link JWT}
     */
    public JWT create(long timestamp) {
        return create(timestamp, null);
    }

    /**
     * 创建Token
     *
     * @param timestamp 过期时间（时间戳）
     * @param jti       JWT唯一ID
     * @return {@link JWT}
     */
    public JWT create(long timestamp, @Nullable String jti) {
        return create(timestamp, jti, null);
    }

    /**
     * 创建Token
     *
     * @param timestamp 过期时间（时间戳）
     * @param jti       JWT唯一ID，可用于防止重复使用
     * @param sub       用户ID，可用于刷新令牌
     * @return {@link JWT}
     */
    public JWT create(long timestamp, @Nullable String jti, @Nullable String sub) {
        var jwt = new JWT();
        jwt.setExpiration(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()));
        if (jti != null) jwt.setUniqueId(jti);
        if (sub != null) jwt.setSubject(sub);
        return jwt;
    }

    /**
     * JWT编码器，使用Jackson树模型序列化header与payload，无反射实现
     */
    private static final class JWTEncoder {

        private static final JsonMapper JSON_MAPPER = JsonHelper.get().getNonNullMapper().rebuild()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
                .build();

        private JWTEncoder() {
        }

        static String encode(JWT jwt, Signer signer) {
            var content = base64UrlEncode(encodeHeader(signer).getBytes(StandardCharsets.UTF_8))
                    + "." + base64UrlEncode(encodePayload(jwt).getBytes(StandardCharsets.UTF_8));
            return content + "." + base64UrlEncode(signer.sign(content));
        }

        private static String encodeHeader(Signer signer) {
            var header = JSON_MAPPER.createObjectNode();
            header.put("alg", signer.getAlgorithm().name());
            header.put("typ", "JWT");
            var kid = signer.getKid();
            if (kid != null) header.put("kid", kid);
            return jsonString(header);
        }

        private static String encodePayload(JWT jwt) {
            var payload = JSON_MAPPER.createObjectNode();
            if (jwt.audience != null) payload.set("aud", toJsonNode(jwt.audience));
            if (jwt.expiration != null) payload.put("exp", jwt.expiration.toEpochSecond());
            if (jwt.issuedAt != null) payload.put("iat", jwt.issuedAt.toEpochSecond());
            if (jwt.issuer != null) payload.put("iss", jwt.issuer);
            if (jwt.uniqueId != null) payload.put("jti", jwt.uniqueId);
            if (jwt.notBefore != null) payload.put("nbf", jwt.notBefore.toEpochSecond());
            if (jwt.subject != null) payload.put("sub", jwt.subject);
            for (var entry : jwt.getOtherClaims().entrySet()) {
                if (entry.getValue() == null) continue;
                payload.set(entry.getKey(), toJsonNode(entry.getValue()));
            }
            return jsonString(payload);
        }

        private static String jsonString(ObjectNode node) {
            try {
                return JSON_MAPPER.writeValueAsString(node);
            } catch (JacksonException e) {
                throw new InvalidJWTException("The JWT could not be serialized.", e);
            }
        }

        private static JsonNode toJsonNode(Object value) {
            if (value instanceof JsonNode node) return node;
            try {
                return JSON_MAPPER.convertValue(value, JsonNode.class);
            } catch (RuntimeException e) {
                throw new InvalidJWTException("The JWT could not be serialized.", e);
            }
        }

        private static String base64UrlEncode(byte[] bytes) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }

    }

    /**
     * JWT解码器，使用Jackson树模型反序列化header与payload，无反射实现
     */
    private static final class JWTDecoder {

        private static final JsonMapper JSON_MAPPER = JsonHelper.get().getMapper().rebuild()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
                .build();

        private JWTDecoder() {
        }

        static JWT decode(String token, Verifier verifier) {
            var parts = token.split("\\.", -1);
            if (parts.length != 3) throw new InvalidJWTException("The encoded JWT is not properly formatted. Expected a three part dot separated string.");

            var header = decodeHeader(parseJson(base64UrlDecode(parts[0])));
            var algorithm = header.algorithm;
            if (algorithm == Algorithm.none) throw new InvalidJWTException("You provided a JWT with a signature and an algorithm of none");
            if (!verifier.canVerify(algorithm)) {
                throw new MissingVerifierException("No Verifier has been provided for verify a signature signed using [" + algorithm.name() + "]");
            }

            verifier.verify(algorithm, (parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8), base64UrlDecode(parts[2]));

            var jwt = decodePayload(parseJson(base64UrlDecode(parts[1])));
            jwt.header = header;
            var now = ZonedDateTime.now(ZoneOffset.UTC);
            if (jwt.isExpired(now)) throw new JWTExpiredException();
            if (jwt.isUnavailableForProcessing(now)) throw new JWTUnavailableForProcessingException();
            return jwt;
        }

        private static Header decodeHeader(JsonNode node) {
            if (!node.isObject()) throw new InvalidJWTException("The JWT header could not be de-serialized.");
            var algNode = node.get("alg");
            if (algNode == null || !algNode.isString()) throw new InvalidJWTException("The JWT header is missing the alg claim.");
            var header = new Header();
            try {
                header.algorithm = Algorithm.valueOf(algNode.stringValue());
            } catch (IllegalArgumentException e) {
                throw new InvalidJWTException("Unsupported JWT algorithm: " + algNode.stringValue(), e);
            }
            var typNode = node.get("typ");
            if (typNode != null) {
                if (typNode.isNull()) {
                    header.type = null;
                } else if (typNode.isString() || typNode.isNumber() || typNode.isBoolean()) {
                    header.type = typNode.asString();
                } else {
                    throw new InvalidJWTException("The JWT header typ claim is invalid.");
                }
            }
            for (var entry : node.properties()) {
                var name = entry.getKey();
                if ("alg".equals(name) || "typ".equals(name)) continue;
                header.set(name, toJavaValue(entry.getValue()));
            }
            return header;
        }

        private static JWT decodePayload(JsonNode node) {
            if (!node.isObject()) throw new InvalidJWTException("The JWT payload could not be de-serialized.");
            var jwt = new JWT();
            for (var entry : node.properties()) {
                var claim = entry.getKey();
                var value = entry.getValue();
                switch (claim) {
                    case "aud" -> jwt.setAudience(toJavaValue(value));
                    case "exp" -> jwt.setExpiration(parseTime(claim, value));
                    case "iat" -> jwt.setIssuedAt(parseTime(claim, value));
                    case "iss" -> jwt.setIssuer(parseString(claim, value));
                    case "jti" -> jwt.setUniqueId(parseString(claim, value));
                    case "nbf" -> jwt.setNotBefore(parseTime(claim, value));
                    case "sub" -> jwt.setSubject(parseString(claim, value));
                    default -> {
                        var javaValue = toJavaValue(value);
                        if (javaValue == null) {
                            jwt.getOtherClaims().put(claim, null);
                        } else {
                            jwt.addClaim(claim, javaValue);
                        }
                    }
                }
            }
            return jwt;
        }

        private static JsonNode parseJson(byte[] bytes) {
            try {
                return JSON_MAPPER.readTree(new String(bytes, StandardCharsets.UTF_8));
            } catch (JacksonException e) {
                throw new InvalidJWTException("The JWT could not be de-serialized.", e);
            }
        }

        private static @Nullable ZonedDateTime parseTime(String claim, JsonNode node) {
            if (node.isNull()) return null;
            if (node.isNumber()) {
                try {
                    var number = node.numberValue();
                    long epochSecond;
                    if (number instanceof BigInteger bigInteger) {
                        epochSecond = bigInteger.longValueExact();
                    } else if (number instanceof BigDecimal bigDecimal) {
                        epochSecond = bigDecimal.longValue();
                    } else {
                        epochSecond = number.longValue();
                    }
                    return Instant.ofEpochSecond(epochSecond).atZone(ZoneOffset.UTC);
                } catch (RuntimeException e) {
                    throw new InvalidJWTException("The " + claim + " claim is invalid.", e);
                }
            }
            if (node.isString()) {
                var text = node.stringValue().trim();
                if (text.isEmpty()) return null;
                try {
                    return Instant.ofEpochSecond(Long.parseLong(text)).atZone(ZoneOffset.UTC);
                } catch (NumberFormatException e) {
                    throw new InvalidJWTException("The " + claim + " claim is invalid.", e);
                }
            }
            throw new InvalidJWTException("The " + claim + " claim is invalid.");
        }

        private static @Nullable String parseString(String claim, JsonNode node) {
            if (node.isNull()) return null;
            if (node.isString() || node.isNumber() || node.isBoolean()) return node.asString();
            throw new InvalidJWTException("The " + claim + " claim is invalid.");
        }

        private static @Nullable Object toJavaValue(JsonNode node) {
            if (node.isNull()) return null;
            if (node.isString()) return node.stringValue();
            if (node.isBoolean()) return node.booleanValue();
            if (node.isNumber()) return node.numberValue();
            if (node.isArray()) {
                var list = new ArrayList<>();
                for (var item : node.values()) list.add(toJavaValue(item));
                return list;
            }
            var map = new LinkedHashMap<String, Object>();
            for (var entry : node.properties()) map.put(entry.getKey(), toJavaValue(entry.getValue()));
            return map;
        }

        private static byte[] base64UrlDecode(String value) {
            try {
                return Base64.getUrlDecoder().decode(value);
            } catch (IllegalArgumentException e) {
                throw new InvalidJWTException("The encoded JWT is not properly Base64 encoded.", e);
            }
        }

    }

}
