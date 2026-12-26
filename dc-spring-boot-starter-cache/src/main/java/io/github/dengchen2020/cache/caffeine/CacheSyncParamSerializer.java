package io.github.dengchen2020.cache.caffeine;

import io.github.dengchen2020.core.utils.JsonHelper;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;
import tools.jackson.core.*;
import tools.jackson.core.util.ByteArrayBuilder;

import java.util.ArrayList;

import static io.github.dengchen2020.core.utils.EmptyConstant.EMPTY_BYTE_ARRAY;

/**
 * {@link CacheSyncParam}的序列化器，无反射
 *
 * @author xiaochen
 * @since 2026/12/15
 */
@NullMarked
final class CacheSyncParamSerializer implements RedisSerializer<CacheSyncParam> {

    static final CacheSyncParamSerializer INSTANCE = new CacheSyncParamSerializer();

    private static final TokenStreamFactory STREAM_FACTORY = JsonHelper.INSTANCE.getNonNullMapper().tokenStreamFactory();
    private static final ObjectReadContext READ_CONTEXT = ObjectReadContext.empty();
    private static final ObjectWriteContext WRITE_CONTEXT = ObjectWriteContext.empty();

    private CacheSyncParamSerializer() {
    }

    @Override
    public byte[] serialize(@Nullable CacheSyncParam param) throws SerializationException {
        if (param == null) return EMPTY_BYTE_ARRAY;
        var bufferRecycler = STREAM_FACTORY._getBufferRecycler();
        try (var builder = new ByteArrayBuilder(bufferRecycler)) {
            try (var gen = STREAM_FACTORY.createGenerator(WRITE_CONTEXT, builder, JsonEncoding.UTF8)) {
                gen.writeStartObject();
                gen.writeNumberProperty("type", param.type());
                var cacheName = param.cacheName();
                if (cacheName != null) {
                    gen.writeName("cacheName");
                    gen.writeStartArray();
                    for (var name : cacheName) {
                        gen.writeString(name);
                    }
                    gen.writeEndArray();
                }
                var key = param.key();
                if (key != null) {
                    switch (key) {
                        case String s -> gen.writeStringProperty("key", s);
                        case Long l -> gen.writeNumberProperty("key", l);
                        case Integer i -> gen.writeNumberProperty("key", i);
                        default -> throw new SerializationException("CacheSyncParam序列化失败：不支持的key类型" + key.getClass().getName());
                    }
                }
                var keyType = param._keyType();
                if (keyType != null) gen.writeStringProperty("_keyType", keyType);
                gen.writeEndObject();
            }
            return builder.getClearAndRelease();
        } catch (JacksonException e) {
            throw new SerializationException("CacheSyncParam序列化失败：" + e.getMessage(), e);
        } finally {
            bufferRecycler.releaseToPool();
        }
    }

    @Override
    public @Nullable CacheSyncParam deserialize(byte @Nullable [] bytes) throws SerializationException {
        if (bytes == null || bytes.length == 0) return null;
        try (var parser = STREAM_FACTORY.createParser(READ_CONTEXT, bytes)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new SerializationException("CacheSyncParam反序列化失败：不是json对象");
            }
            var type = 0;
            String[] cacheName = null;
            Object key = null;
            String keyType = null;
            for (var name = parser.nextName(); name != null; name = parser.nextName()) {
                var token = parser.nextToken();
                switch (name) {
                    case "type" -> type = readInt(parser, token);
                    case "cacheName" -> cacheName = readStringArray(parser, token);
                    case "key" -> key = readKey(parser, token);
                    case "_keyType" -> keyType = readString(parser, token);
                    default -> parser.skipChildren();
                }
            }
            if (parser.currentToken() != JsonToken.END_OBJECT) {
                throw new SerializationException("CacheSyncParam反序列化失败：json对象未结束");
            }
            return new CacheSyncParam(type, cacheName, key, keyType);
        } catch (SerializationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SerializationException("CacheSyncParam反序列化失败：" + e.getMessage(), e);
        }
    }

    private static String @Nullable [] readStringArray(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token != JsonToken.START_ARRAY) throw new SerializationException("CacheSyncParam反序列化失败：cacheName不是数组");
        var values = new ArrayList<String>();
        for (var elementToken = parser.nextToken(); elementToken != JsonToken.END_ARRAY; elementToken = parser.nextToken()) {
            if (elementToken == JsonToken.VALUE_STRING) values.add(parser.getString());
            else throw new SerializationException("CacheSyncParam反序列化失败：cacheName元素不是字符串");
        }
        return values.toArray(String[]::new);
    }

    private static @Nullable Object readKey(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token == JsonToken.VALUE_STRING) return parser.getString();
        if (token == JsonToken.VALUE_NUMBER_INT) {
            var value = parser.getLongValue();
            return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (Object) (int) value : (Object) value;
        }
        throw new SerializationException("CacheSyncParam反序列化失败：key不是字符串或整数");
    }

    private static int readInt(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return 0;
        if (token != JsonToken.VALUE_NUMBER_INT) throw new SerializationException("CacheSyncParam反序列化失败：type不是整数");
        return parser.getIntValue();
    }

    private static @Nullable String readString(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token != JsonToken.VALUE_STRING) throw new SerializationException("CacheSyncParam反序列化失败：_keyType不是字符串");
        return parser.getString();
    }

}
