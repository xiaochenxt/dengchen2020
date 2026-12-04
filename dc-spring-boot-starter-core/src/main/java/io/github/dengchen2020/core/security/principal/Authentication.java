package io.github.dengchen2020.core.security.principal;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.annotation.Nonnull;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;

import java.security.Principal;

/**
 * 认证信息
 * @author xiaochen
 * @since 2024/4/28
 */
public interface Authentication extends Principal {

    static Authentication create(@Nonnull String userId) {
        return new SimpleUserAuthentication(userId);
    }

    static Authentication createAnonymous(@Nullable String name) {
        if (name == null) return AnonymousAuthentication.INSTANCE;
        return new AnonymousAuthentication(name);
    }

    /**
     * @return 用户id（匿名默认没有该值），最好是纯数字，不能包含:，特殊字符均不能有
     */
    String userId();

    /**
     * @return 是否是匿名（未经认证）用户请求
     */
    default boolean anonymous() {
        return false;
    }

    /**
     * 返回用户的唯一标识
     * @return 用户的唯一标识
     */
    @JsonIgnore
    @Override
    default String getName() {
        return userId();
    }

    /**
     * 设置属性
     * @param name 属性名
     * @param value 属性值
     */
    default void setAttribute(String name, String value) {}

    /**
     * 获取属性
     * @param name 属性名
     * @return 属性值
     */
    default String getAttribute(String name) {
        return null;
    }

    /**
     * 认证成功后的回调处理
     * @param request {@link HttpServletRequest}
     */
    default void afterAuthentication(HttpServletRequest request) {

    }

}
