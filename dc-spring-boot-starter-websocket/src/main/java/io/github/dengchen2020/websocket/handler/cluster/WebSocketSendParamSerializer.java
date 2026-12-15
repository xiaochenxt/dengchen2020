package io.github.dengchen2020.websocket.handler.cluster;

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
 * {@link WebSocketSendParam}的序列化器，无反射
 *
 * @author xiaochen
 */
@NullMarked
final class WebSocketSendParamSerializer implements RedisSerializer<WebSocketSendParam> {

    static final WebSocketSendParamSerializer INSTANCE = new WebSocketSendParamSerializer();

    private static final TokenStreamFactory STREAM_FACTORY = JsonHelper.INSTANCE.getNonNullMapper().tokenStreamFactory();
    private static final ObjectReadContext READ_CONTEXT = ObjectReadContext.empty();
    private static final ObjectWriteContext WRITE_CONTEXT = ObjectWriteContext.empty();

    private WebSocketSendParamSerializer() {
    }

    @Override
    public byte[] serialize(@Nullable WebSocketSendParam param) throws SerializationException {
        if (param == null) return EMPTY_BYTE_ARRAY;
        var bufferRecycler = STREAM_FACTORY._getBufferRecycler();
        try (var builder = new ByteArrayBuilder(bufferRecycler)) {
            try (var gen = STREAM_FACTORY.createGenerator(WRITE_CONTEXT, builder, JsonEncoding.UTF8)) {
                gen.writeStartObject();
                var userId = param.userId();
                if (userId != null) {
                    gen.writeName("userId");
                    gen.writeStartArray();
                    for (var id : userId) {
                        gen.writeString(id);
                    }
                    gen.writeEndArray();
                }
                var tenantId = param.tenantId();
                if (tenantId != null) gen.writeNumberProperty("tenantId", tenantId);
                var msg = param.msg();
                if (msg != null) gen.writeBinaryProperty("msg", msg);
                gen.writeNumberProperty("type", param.type());
                gen.writeNumberProperty("msgType", param.msgType());
                var closeCode = param.closeCode();
                if (closeCode != null) gen.writeNumberProperty("closeCode", closeCode);
                var closeReason = param.closeReason();
                if (closeReason != null) gen.writeStringProperty("closeReason", closeReason);
                gen.writeEndObject();
            }
            return builder.getClearAndRelease();
        } catch (JacksonException e) {
            throw new SerializationException("WebSocketSendParam序列化失败：" + e.getMessage(), e);
        } finally {
            bufferRecycler.releaseToPool();
        }
    }

    @Override
    public @Nullable WebSocketSendParam deserialize(byte @Nullable [] bytes) throws SerializationException {
        if (bytes == null || bytes.length == 0) return null;
        try (var parser = STREAM_FACTORY.createParser(READ_CONTEXT, bytes)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new SerializationException("WebSocketSendParam反序列化失败：不是json对象");
            }
            String[] userId = null;
            Long tenantId = null;
            byte[] msg = null;
            var type = 0;
            var msgType = 0;
            Integer closeCode = null;
            String closeReason = null;
            for (var name = parser.nextName(); name != null; name = parser.nextName()) {
                var token = parser.nextToken();
                switch (name) {
                    case "userId" -> userId = readStringArray(parser, token);
                    case "tenantId" -> tenantId = readLong(parser, token);
                    case "msg" -> msg = readBinary(parser, token);
                    case "type" -> type = readInt(parser, token);
                    case "msgType" -> msgType = readInt(parser, token);
                    case "closeCode" -> closeCode = readNullableInt(parser, token);
                    case "closeReason" -> closeReason = readString(parser, token);
                    default -> parser.skipChildren();
                }
            }
            if (parser.currentToken() != JsonToken.END_OBJECT) {
                throw new SerializationException("WebSocketSendParam反序列化失败：json对象未结束");
            }
            return new WebSocketSendParam(userId, tenantId, msg, type, msgType, closeCode, closeReason);
        } catch (SerializationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SerializationException("WebSocketSendParam反序列化失败：" + e.getMessage(), e);
        }
    }

    private static String @Nullable [] readStringArray(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token != JsonToken.START_ARRAY) throw new SerializationException("WebSocketSendParam反序列化失败：userId不是数组");
        var values = new ArrayList<String>();
        for (var elementToken = parser.nextToken(); elementToken != JsonToken.END_ARRAY; elementToken = parser.nextToken()) {
            if (elementToken == JsonToken.VALUE_STRING) values.add(parser.getString());
            else throw new SerializationException("WebSocketSendParam反序列化失败：userId元素不是字符串");
        }
        return values.toArray(String[]::new);
    }

    private static @Nullable Long readLong(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token != JsonToken.VALUE_NUMBER_INT) throw new SerializationException("WebSocketSendParam反序列化失败：tenantId不是整数");
        return parser.getLongValue();
    }

    private static byte @Nullable [] readBinary(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token != JsonToken.VALUE_STRING) throw new SerializationException("WebSocketSendParam反序列化失败：msg不是字符串");
        return parser.getBinaryValue();
    }

    private static int readInt(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return 0;
        if (token != JsonToken.VALUE_NUMBER_INT) throw new SerializationException("WebSocketSendParam反序列化失败：值不是整数");
        return parser.getIntValue();
    }

    private static @Nullable Integer readNullableInt(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token != JsonToken.VALUE_NUMBER_INT) throw new SerializationException("WebSocketSendParam反序列化失败：closeCode不是整数");
        return parser.getIntValue();
    }

    private static @Nullable String readString(JsonParser parser, JsonToken token) {
        if (token == JsonToken.VALUE_NULL) return null;
        if (token != JsonToken.VALUE_STRING) throw new SerializationException("WebSocketSendParam反序列化失败：closeReason不是字符串");
        return parser.getString();
    }

}
