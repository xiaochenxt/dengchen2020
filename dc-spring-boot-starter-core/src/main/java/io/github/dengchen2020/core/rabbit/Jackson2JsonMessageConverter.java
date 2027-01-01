package io.github.dengchen2020.core.rabbit;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConversionException;

import java.lang.reflect.Modifier;
import java.lang.reflect.Type;

/**
 * 增强{@link org.springframework.amqp.support.converter.Jackson2JsonMessageConverter}，兼容byes[]和String和Object之间的互相转换
 *
 * @author xiaochen
 * @since 2024/8/21
 */
public class Jackson2JsonMessageConverter extends org.springframework.amqp.support.converter.Jackson2JsonMessageConverter {

    public Jackson2JsonMessageConverter() {
    }

    public Jackson2JsonMessageConverter(ObjectMapper jsonObjectMapper, String... trustedPackages) {
        super(jsonObjectMapper, trustedPackages);
    }

    @Override
    public Object fromMessage(Message message) throws MessageConversionException {
        MessageProperties properties = message.getMessageProperties();
        if (properties != null) {
            try {
                JavaType targetJavaType = getJavaTypeMapper()
                        .toJavaType(properties);
                if (targetJavaType.isTypeOrSubTypeOf(byte[].class)) {
                    return message.getBody();
                } else if (targetJavaType.isTypeOrSubTypeOf(String.class)) {
                    var contentEncoding = properties.getContentEncoding();
                    return new String(message.getBody(), contentEncoding != null ? contentEncoding : getDefaultCharset());
                }
            } catch (Exception ignored) {

            }
            properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        }
        return super.fromMessage(message);

    }

    @Override
    protected Message createMessage(Object object, MessageProperties messageProperties, Type genericType) throws MessageConversionException {
        try {
            byte[] body = null;
            if (object instanceof byte[] bytes) {
                messageProperties.setContentType(MessageProperties.CONTENT_TYPE_BYTES);
                body = bytes;
            } else if (object instanceof String str) {
                messageProperties.setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN);
                var defaultCharset = getDefaultCharset();
                messageProperties.setContentEncoding(defaultCharset);
                body = str.getBytes(defaultCharset);
            }
            if (body != null) {
                messageProperties.setContentLength(body.length);
                if (getClassMapper() == null) {
                    JavaType type = this.objectMapper.constructType(
                            genericType == null ? object.getClass() : genericType);
                    if (genericType != null && !type.isContainerType()
                            && Modifier.isAbstract(type.getRawClass().getModifiers())) {
                        type = this.objectMapper.constructType(object.getClass());
                    }
                    getJavaTypeMapper().fromJavaType(type, messageProperties);
                }
                else {
                    getClassMapper().fromClass(object.getClass(), messageProperties);
                }
                return new Message(body, messageProperties);
            }
        } catch (Exception ignored) {

        }
        return super.createMessage(object, messageProperties, genericType);
    }

}
